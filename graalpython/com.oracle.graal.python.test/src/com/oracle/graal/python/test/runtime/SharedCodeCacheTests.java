/*
 * Copyright (c) 2026, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * The Universal Permissive License (UPL), Version 1.0
 *
 * Subject to the condition set forth below, permission is hereby granted to any
 * person obtaining a copy of this software, associated documentation and/or
 * data (collectively the "Software"), free of charge and under any and all
 * copyright rights in the Software, and any and all patent rights owned or
 * freely licensable by each licensor hereunder covering either (i) the
 * unmodified Software as contributed to or provided by such licensor, or (ii)
 * the Larger Works (as defined below), to deal in both
 *
 * (a) the Software, and
 *
 * (b) any piece of software and/or hardware listed in the lrgrwrks.txt file if
 * one is included with the Software each a "Larger Work" to which the Software
 * is contributed by such licensors),
 *
 * without restriction, including without limitation the rights to copy, create
 * derivative works of, display, perform, and distribute the Software and make,
 * use, sell, offer for sale, import, export, have made, and have sold the
 * Software and the Larger Work(s), and to sublicense the foregoing rights on
 * either these or other terms.
 *
 * This license is subject to the following condition:
 *
 * The above copyright notice and either this complete permission notice or at a
 * minimum a reference to the UPL must be included in all copies or substantial
 * portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.oracle.graal.python.test.runtime;

import static com.oracle.graal.python.nodes.BuiltinNames.T___GRAALPYTHON__;
import static com.oracle.graal.python.util.PythonUtils.toTruffleStringUncached;
import static com.oracle.graal.python.util.PythonUtils.tsLiteral;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.Value;
import org.junit.Test;

import com.oracle.graal.python.builtins.objects.code.PCode;
import com.oracle.graal.python.lib.PyObjectCallMethodObjArgs;
import com.oracle.graal.python.nodes.bytecode_dsl.PBytecodeDSLRootNode;
import com.oracle.graal.python.nodes.bytecode_dsl.PBytecodeDSLRootNode.TraceLine;
import com.oracle.graal.python.nodes.bytecode_dsl.PBytecodeDSLRootNodeGen;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.truffle.api.bytecode.BytecodeConfig;

public class SharedCodeCacheTests {

    private static final int CODE_COUNT = 8;
    private static final int WORKER_COUNT = 4;
    private static final int TIMEOUT_SECONDS = 60;
    private static final BytecodeConfig TRACE_LINE_CONFIG = PBytecodeDSLRootNodeGen.newConfigBuilder().addInstrumentation(TraceLine.class).build();

    @Test
    public void executeCachedCodeInParallel() throws Exception {
        try (Engine engine = Engine.create();
                        Context seedContext = Context.newBuilder("python").engine(engine).build()) {
            seedContext.initialize("python");
            PBytecodeDSLRootNode[] cachedRoots = new PBytecodeDSLRootNode[CODE_COUNT];
            for (int i = 0; i < CODE_COUNT; i++) {
                cachedRoots[i] = compileImportSource(seedContext, i).getRootNode();
            }

            CyclicBarrier start = new CyclicBarrier(WORKER_COUNT);
            ExecutorService executor = Executors.newFixedThreadPool(WORKER_COUNT);
            try {
                ExecutorCompletionService<byte[][]> workers = new ExecutorCompletionService<>(executor);
                for (int i = 0; i < WORKER_COUNT; i++) {
                    int input = i + 1;
                    boolean reparse = i == 0;
                    workers.submit(() -> {
                        byte[][] dumps = new byte[CODE_COUNT][];
                        try (Context context = Context.newBuilder("python").engine(engine).build()) {
                            Value execute = context.eval("python", """
                                            def execute(code, value):
                                                namespace = {"value": value}
                                                exec(code, namespace)
                                                return namespace["result"]
                                            execute
                                            """);
                            Value dump = context.eval("python", """
                                            import io
                                            import marshal

                                            def dump(code):
                                                buffer = io.BytesIO()
                                                marshal.dump(code, buffer)
                                                return buffer.getvalue()
                                            dump
                                            """);
                            for (int index = 0; index < CODE_COUNT; index++) {
                                PCode code = compileImportSource(context, index);
                                PBytecodeDSLRootNode root = code.getRootNode();
                                assertSame(cachedRoots[index], root);
                                Value codeValue = context.asValue(code);
                                start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                                assertEquals("code " + index + ", input " + input,
                                                input * (index + 1) + 2, execute.execute(codeValue, input).asInt());
                                // Release the metadata update and the marshal dumps together.
                                start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                                if (reparse) {
                                    context.enter();
                                    try {
                                        assertTrue("Expected a metadata reparse for code " + index, root.getRootNodes().update(TRACE_LINE_CONFIG));
                                    } finally {
                                        context.leave();
                                    }
                                }
                                Value bytes = dump.execute(codeValue);
                                byte[] serialized = new byte[Math.toIntExact(bytes.getBufferSize())];
                                bytes.readBuffer(0, serialized, 0, serialized.length);
                                dumps[index] = serialized;
                            }
                        }
                        return dumps;
                    });
                }
                List<byte[][]> workerDumps = new ArrayList<>();
                for (int i = 0; i < WORKER_COUNT; i++) {
                    Future<byte[][]> worker = workers.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    assertNotNull("Timed out waiting for a worker", worker);
                    workerDumps.add(worker.get());
                }
                byte[][] expectedDumps = workerDumps.getFirst();
                for (int worker = 1; worker < workerDumps.size(); worker++) {
                    byte[][] actualDumps = workerDumps.get(worker);
                    for (int index = 0; index < CODE_COUNT; index++) {
                        assertArrayEquals("code " + index, expectedDumps[index], actualDumps[index]);
                    }
                }
            } finally {
                executor.shutdownNow();
                executor.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
        }
    }

    @SuppressWarnings("try")
    private static PCode compileImportSource(Context context, int index) {
        // The finally block makes each parse allocate temporary locals in the compiler.
        byte[] source = """
                        import sys
                        line = sys._getframe().f_lineno
                        try:
                            result = value * %d
                        finally:
                            result += line
                        """.formatted(index + 1).getBytes(StandardCharsets.UTF_8);
        context.enter();
        try (GilNode.UncachedAcquire ignored = GilNode.uncachedAcquire()) {
            PythonContext pythonContext = PythonContext.get(null);
            return (PCode) PyObjectCallMethodObjArgs.executeUncached(pythonContext.lookupBuiltinModule(T___GRAALPYTHON__),
                            tsLiteral("compile_import_source"), PFactory.createBytes(pythonContext.getLanguage(), source),
                            toTruffleStringUncached("shared-code-" + index + ".py"));
        } finally {
            context.leave();
        }
    }
}
