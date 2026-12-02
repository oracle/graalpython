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
package com.oracle.graal.python.test.builtin.objects.cext;

import static com.oracle.graal.python.test.integration.Utils.SUPPORTS_NATIVE_MODULE_ISOLATION;
import static com.oracle.graal.python.test.integration.Utils.SUPPORTS_PANAMA;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Assume;
import org.junit.Test;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeCompanions;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.str.StringNodes.StringMaterializeNode;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.nativeaccess.NativeMemory;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.test.PythonTests;
import com.oracle.truffle.api.strings.TruffleString;

public class NativeStringLifetimeTest {
    private static void assertIndependent(String expected, TruffleString string) {
        assertFalse(string.isNative());
        TruffleString utf8 = string.switchEncodingUncached(TruffleString.Encoding.UTF_8);
        assertFalse(utf8.isNative());
        assertEquals(expected, utf8.toJavaStringUncached());
        assertEquals(expected, string.switchEncodingUncached(TS_ENCODING).toJavaStringUncached());
    }

    @Test
    @SuppressWarnings("try")
    public void materializedUnicodeOutlivesContext() {
        Assume.assumeTrue("Requires native-module isolation", SUPPORTS_NATIVE_MODULE_ISOLATION);
        Assume.assumeTrue("Requires JEP 454 support for the C API", SUPPORTS_PANAMA);
        List<TruffleString> retained = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        PythonTests.enterContext(Map.of("python.IsolateNativeModules", "true"), new String[0]);
        try (GilNode.UncachedAcquire ignored = GilNode.uncachedAcquire()) {
            CApiContext.ensureCapiWasLoaded("native string lifetime test");
            int[] characters = {'a', 0xe9, 0x20ac, 0x1f600};
            for (int character : characters) {
                int kind = character <= 0xff ? 1 : character <= 0xffff ? 2 : 4;
                for (int length : new int[]{37, 256 * 1024}) {
                    PString string = PFactory.createString(PythonLanguage.get(null), null);
                    long size = (long) length * kind;
                    long pointer = NativeCompanions.get().allocateUnicode(string, PythonObject.MANAGED_REFCNT + 1,
                                    length, size, kind, character < 128, size + kind);
                    long data = CStructAccess.readPtrField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyUnicodeObject__data);
                    for (int i = 0; i < length; i++) {
                        if (kind == 1) {
                            NativeMemory.writeByteArrayElement(data, i, (byte) character);
                        } else if (kind == 2) {
                            NativeMemory.writeShortArrayElement(data, i, (short) character);
                        } else {
                            NativeMemory.writeIntArrayElement(data, i, character);
                        }
                    }
                    TruffleString materialized = StringMaterializeNode.executeUncached(string);
                    // Poison the still-live native allocation for a deterministic check, then
                    // retain only the TruffleString across context shutdown, as an AST could.
                    NativeMemory.memset(data, (byte) 0, size);
                    String value = new String(Character.toChars(character)).repeat(length);
                    assertIndependent(value, materialized);
                    retained.add(materialized);
                    expected.add(value);
                }
            }
        } finally {
            PythonTests.closeContext();
        }
        PythonTests.enterContext();
        try {
            for (int i = 0; i < retained.size(); i++) {
                assertIndependent(expected.get(i), retained.get(i));
            }
        } finally {
            PythonTests.closeContext();
        }
    }
}
