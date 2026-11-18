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
package com.oracle.graal.python.builtins.objects.cext.capi;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.AttributeError;
import static com.oracle.graal.python.nodes.BuiltinNames.T_BUILTINS;
import static com.oracle.graal.python.nodes.BuiltinNames.T___MAIN__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___MODULE__;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;

import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.ReadObjectNode;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeFlags;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.lib.PyUnicodeCheckNode;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.attributes.ReadAttributeFromObjectNode;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleStringBuilder;

/**
 * C API string ownership and derived-name caches for one managed type with a native mirror. Access
 * is protected by the GIL. The context holds these entries under weak type keys; entries must not
 * refer back to their type or retain arbitrary module objects. Python class fields and normal
 * attribute lookup keep their managed values.
 */
public final class ManagedTypeNativeMetadata {
    private PString name;
    private PString qualName;
    private TruffleString moduleInput;
    private PString moduleName;
    private PString staticFullName;
    private TruffleString fullQualInput;
    private TruffleString fullModuleInput;
    private PString dottedName;
    private PString colonName;

    private static boolean isHeapType(PythonManagedClass type) {
        return (TypeNodes.GetTypeFlagsNode.executeUncached(type) & TypeFlags.HEAPTYPE) != 0;
    }

    @TruffleBoundary
    public PString getName(PythonManagedClass type, boolean qualified) {
        boolean heapType = isHeapType(type);
        TruffleString value = qualified && heapType ? type.getQualName() : type.getName();
        PString cached = qualified ? qualName : name;
        if (cached == null || cached.getMaterialized() != value) {
            Object existing = heapType ? ReadObjectNode.getUncached().read(type.getNativePointer(),
                            qualified ? CFields.PyHeapTypeObject__ht_qualname : CFields.PyHeapTypeObject__ht_name) : null;
            // Reuse the exported name unless a rename has changed its managed value.
            if (existing instanceof PString string && string.isMaterialized() && string.getMaterialized() == value) {
                cached = string;
            } else {
                cached = PFactory.createString(PythonContext.get(null).getLanguage(), value);
            }
            if (qualified) {
                qualName = cached;
            } else {
                name = cached;
            }
        }
        return cached;
    }

    private static Object readModule(PythonManagedClass type) {
        Object value = ReadAttributeFromObjectNode.getUncached().execute(type, T___MODULE__);
        if (value == PNone.NO_VALUE) {
            throw PRaiseNode.raiseStatic(null, AttributeError, T___MODULE__);
        }
        return value;
    }

    @TruffleBoundary
    public Object getModuleName(PythonManagedClass type) {
        Object value;
        if (isHeapType(type)) {
            value = readModule(type);
        } else {
            if (moduleName != null) {
                return moduleName;
            }
            TruffleString tpName = TypeNodes.GetTpNameNode.executeUncached(type);
            int length = tpName.codePointLengthUncached(TS_ENCODING);
            int dot = tpName.lastIndexOfCodePointUncached('.', length, 0, TS_ENCODING);
            value = dot < 0 ? T_BUILTINS : tpName.substringUncached(0, dot, TS_ENCODING, true);
        }
        if (value instanceof TruffleString string) {
            if (moduleName == null || moduleInput != string) {
                moduleName = PFactory.createString(PythonContext.get(null).getLanguage(), string);
                moduleInput = string;
            }
            return moduleName;
        }
        // __module__ can be an arbitrary object, including one referring back to the type.
        return value;
    }

    @TruffleBoundary
    public PString getFullyQualifiedName(PythonManagedClass type, int separator) {
        PythonContext context = PythonContext.get(null);
        if (!isHeapType(type)) {
            if (staticFullName == null) {
                staticFullName = PFactory.createString(context.getLanguage(), TypeNodes.GetTpNameNode.executeUncached(type));
            }
            return staticFullName;
        }
        TruffleString qualified = type.getQualName();
        Object module = readModule(type);
        if (!PyUnicodeCheckNode.executeUncached(module)) {
            return getName(type, true);
        }
        TruffleString moduleString = CastToTruffleStringNode.castKnownStringUncached(module);
        if (T_BUILTINS.equalsUncached(moduleString, TS_ENCODING) || T___MAIN__.equalsUncached(moduleString, TS_ENCODING)) {
            return getName(type, true);
        }
        // Validate against live metadata, including writes through an exposed type dictionary.
        if (fullQualInput != qualified || fullModuleInput != moduleString) {
            fullQualInput = qualified;
            fullModuleInput = moduleString;
            dottedName = null;
            colonName = null;
        }
        PString cached = separator == '.' ? dottedName : separator == ':' ? colonName : null;
        if (cached == null) {
            var builder = TruffleStringBuilder.createUTF32();
            builder.appendStringUncached(moduleString);
            builder.appendCodePointUncached(separator);
            builder.appendStringUncached(qualified);
            cached = PFactory.createString(context.getLanguage(), builder.toStringUncached());
            if (separator == '.') {
                dottedName = cached;
            } else if (separator == ':') {
                colonName = cached;
            }
        }
        return cached;
    }
}
