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

import static com.oracle.graal.python.test.integration.Utils.SUPPORTS_PANAMA;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProviderException;
import java.util.Map;
import java.util.Random;

import org.graalvm.polyglot.Context;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.Assume;

import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.test.PythonTests;

public class PythonContextEntropyTests {

    @Before
    public void checkLinuxOnly() {
        Assume.assumeTrue(System.getProperty("os.name").toLowerCase().contains("linux"));
    }

    @After
    public void tearDown() {
        PythonTests.closeContext();
    }

    @Test
    public void fixedInitializationEntropySourceSeedsHashSecretDeterministically() {
        long seed = 0x1234ABCDL;
        PythonTests.enterContext(Map.of("python.InitializationEntropySource", "fixed:0x1234ABCD"), new String[0]);
        PythonContext context = PythonContext.get(null);

        byte[] expected = new byte[24];
        new Random(seed).nextBytes(expected);

        assertArrayEquals(expected, context.createHashSecret());
    }

    @Test
    public void nativeImportInitializesHashSecretFromConfiguredPath() throws IOException {
        Assume.assumeTrue(SUPPORTS_PANAMA);
        byte[] expected = new byte[24];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (byte) (i + 1);
        }
        Path tempFile = Files.createTempFile("graalpy-init-entropy-", ".bin");
        try {
            Context context = PythonTests.enterContext(Map.of("python.InitializationEntropySource", "device:" + tempFile, "python.IsolateNativeModules", "true"), new String[0]);
            // Managed startup must succeed with an empty source. Supply the secret only before
            // loading the first native extension.
            Files.write(tempFile, expected);
            context.eval("python", "import _testcapi");
            assertArrayEquals(expected, PythonContext.get(null).getCApiContext().getHashSecret());
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    public void deviceInitializationEntropySourceThrowsProviderExceptionWhenExhausted() throws IOException {
        Path tempFile = Files.createTempFile("graalpy-init-entropy-short-", ".bin");
        Files.write(tempFile, new byte[]{1, 2, 3, 4});

        try {
            PythonTests.enterContext(Map.of("python.InitializationEntropySource", "device:" + tempFile), new String[0]);
            ProviderException e = assertThrows(ProviderException.class, () -> PythonContext.get(null).createHashSecret());
            assertTrue(e.getMessage().contains("initialization entropy device exhausted"));
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }
}
