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
package com.oracle.graal.python.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

import java.util.concurrent.atomic.AtomicInteger;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Engine;
import org.junit.Test;

import com.oracle.graal.python.builtins.objects.frame.PFrame.Reference;
import com.oracle.graal.python.builtins.objects.function.PArguments;
import com.oracle.graal.python.nodes.PRootNode;
import com.oracle.graal.python.nodes.frame.ReadFrameNode;
import com.oracle.graal.python.runtime.CallerFlags;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.frame.FrameInstance.FrameAccess;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.instrumentation.EventBinding;
import com.oracle.truffle.api.instrumentation.ExecutionEventNode;
import com.oracle.truffle.api.instrumentation.ExecutionEventNodeFactory;
import com.oracle.truffle.api.instrumentation.Instrumenter;
import com.oracle.truffle.api.instrumentation.SourceSectionFilter;
import com.oracle.truffle.api.instrumentation.StandardTags.RootTag;
import com.oracle.truffle.api.instrumentation.TruffleInstrument;
import com.oracle.truffle.api.nodes.Node;

public class ReadFrameTest {
    private static final String INSTRUMENT_ID = "read-frame-test";

    @Test
    public void skipRecursiveFrameBeforeCalleeEntry() {
        try (Engine engine = Engine.create();
                        Context context = Context.newBuilder("python").engine(engine).build()) {
            AtomicInteger checked = new AtomicInteger();
            Instrumenter instrumenter = engine.getInstruments().get(INSTRUMENT_ID).lookup(Instrumenter.class);
            SourceSectionFilter filter = SourceSectionFilter.newBuilder().tagIs(RootTag.class).rootNameIs("recursive_target"::equals).build();
            EventBinding<ExecutionEventNodeFactory> binding = instrumenter.attachExecutionEventFactory(filter, event -> new ExecutionEventNode() {
                @Override
                protected void onEnter(VirtualFrame frame) {
                    Node location = event.getInstrumentedNode();
                    PRootNode root = (PRootNode) location.getRootNode();
                    if (PArguments.getArgument(frame, 0).equals(1)) {
                        root.updateCallerFlags(CallerFlags.NEEDS_FRAME_REFERENCE);
                        return;
                    }

                    // RootTag runs before the prolog, so the inner invocation still holds the outer
                    // invocation's reference. The root check alone accepts both invocations.
                    Reference outer = PArguments.getFrameInfo(frame);
                    assertNotNull(outer);
                    assertSame(root, outer.getRootNode());
                    Frame top = ReadFrameNode.getCurrentFrame(location, FrameAccess.READ_ONLY, CallerFlags.NEEDS_FRAME_REFERENCE);
                    assertNotNull(top);
                    assertSame(outer, PArguments.getFrameInfo(top));
                    assertEquals(1, PArguments.getArgument(top, 0));

                    ReadFrameNode.StackWalkResult caller = ReadFrameNode.getFrame(location, outer, FrameAccess.READ_ONLY,
                                    ReadFrameNode.AllPythonFramesSelector.INSTANCE, 1, CallerFlags.NEEDS_FRAME_REFERENCE);
                    assertNotNull(caller);
                    assertEquals("<module>", caller.rootNode().getName());
                    checked.incrementAndGet();
                }
            });
            try {
                context.eval("python", """
                                def recursive_target(depth):
                                    if depth:
                                        recursive_target(depth - 1)
                                recursive_target(1)
                                """);
                assertEquals(1, checked.get());
            } finally {
                binding.dispose();
            }
        }
    }

    @TruffleInstrument.Registration(id = INSTRUMENT_ID, services = Instrumenter.class)
    public static final class ReadFrameInstrument extends TruffleInstrument {
        @Override
        protected void onCreate(Env env) {
            env.registerService(env.getInstrumenter());
        }
    }
}
