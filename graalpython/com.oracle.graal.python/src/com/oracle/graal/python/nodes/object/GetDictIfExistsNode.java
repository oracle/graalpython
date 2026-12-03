/*
 * Copyright (c) 2021, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.nodes.object;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.SystemError;
import static com.oracle.graal.python.builtins.objects.cext.capi.NativeCAPISymbol.FUN_PY_OBJECT_GET_DICT_PTR;
import static com.oracle.graal.python.builtins.objects.cext.structs.CFields.PyObject__ob_type;
import static com.oracle.graal.python.builtins.objects.cext.structs.CFields.PyTypeObject__tp_dict;
import static com.oracle.graal.python.builtins.objects.cext.structs.CFields.PyTypeObject__tp_dictoffset;
import static com.oracle.graal.python.builtins.objects.cext.structs.CFields.PyTypeObject__tp_flags;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readLongField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readPtrField;
import static com.oracle.graal.python.builtins.objects.type.TypeFlags.MANAGED_DICT;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.NULLPTR;

import java.lang.ref.Reference;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionInvoker;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.ReadObjectNode;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.WriteObjectNewRefNode;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.module.PythonModule;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetTypeFlagsNode;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.IsTypeNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.HiddenAttr;
import com.oracle.graal.python.nodes.HiddenAttr.ReadNode;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.nativeaccess.NativeFunctionPointer;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Idempotent;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;

@GenerateUncached
@GenerateInline(false)       // footprint reduction 36 -> 17
public abstract class GetDictIfExistsNode extends PNodeWithContext {
    @NeverDefault
    public static GetDictIfExistsNode create() {
        return GetDictIfExistsNodeGen.create();
    }

    public abstract PDict execute(Object object);

    public abstract PDict execute(PythonAbstractNativeObject object);

    public abstract PDict execute(PythonObject object);

    @Specialization(guards = {"object.getShape() == cachedShape", "hasNoDict(cachedShape)"}, limit = "1")
    static PDict getNoDictCachedShape(@SuppressWarnings("unused") PythonObject object,
                    @SuppressWarnings("unused") @Cached("object.getShape()") Shape cachedShape) {
        assert !PythonOptions.detailedAssertionsEnabled() || getDictUncached(object) == null;
        return null;
    }

    @Specialization(guards = "hasNoDict(object.getShape())", replaces = "getNoDictCachedShape")
    static PDict getNoDict(@SuppressWarnings("unused") PythonObject object) {
        assert !PythonOptions.detailedAssertionsEnabled() || getDictUncached(object) == null;
        return null;
    }

    @Idempotent
    protected static boolean hasNoDict(Shape shape) {
        return (shape.getFlags() & PythonObject.HAS_DICT) == 0;
    }

    @Specialization(guards = {"isSingleContext()", "object == cached", "dictIsConstant(cached)", "dict != null"}, limit = "1")
    static PDict getConstant(@SuppressWarnings("unused") PythonObject object,
                    @SuppressWarnings("unused") @Cached(value = "object", weak = true) PythonObject cached,
                    @Cached(value = "getDictUncached(object)", weak = true) PDict dict) {
        return dict;
    }

    @Idempotent
    protected static boolean dictIsConstant(PythonObject object) {
        return object instanceof PythonModule || object instanceof PythonManagedClass;
    }

    public static PDict getDictUncached(PythonObject object) {
        return (PDict) ReadNode.executeUncached(object, HiddenAttr.DICT, null);
    }

    @Specialization(replaces = "getConstant")
    @InliningCutoff
    static PDict doPythonObject(PythonObject object,
                    @Bind Node inliningTarget,
                    @Cached ReadNode readHiddenAttrNode) {
        return (PDict) readHiddenAttrNode.execute(inliningTarget, object, HiddenAttr.DICT, null);
    }

    @Specialization
    @InliningCutoff
    static PDict doNativeObject(PythonAbstractNativeObject object,
                    @Bind Node inliningTarget,
                    @Cached IsTypeNode isTypeNode,
                    @Cached ReadObjectNode getNativeDict,
                    @Cached ReadObjectNode readObjectNode,
                    @Cached WriteObjectNewRefNode writeObjectNode,
                    @Cached InlinedBranchProfile createDict) {
        if (isTypeNode.execute(inliningTarget, object)) {
            // Optimization for native types: read at the known offset instead of calling
            // _PyObject_GetDictPtr()
            Object dict = getNativeDict.readFromObj(object, PyTypeObject__tp_dict);
            if (dict instanceof PDict pdict) {
                return pdict;
            } else {
                return null;
            }
        }

        try {
            long objectPtr = object.getPtr();
            long typePtr = readPtrField(objectPtr, PyObject__ob_type);
            long typeFlags = readLongField(typePtr, PyTypeObject__tp_flags);
            // Compare the layout flag used here. Native mirrors can differ in other flags.
            assert !PythonOptions.detailedAssertionsEnabled() ||
                            (typeFlags & MANAGED_DICT) == (GetTypeFlagsNode.executeUncached(GetClassNode.executeUncached(object)) & MANAGED_DICT);

            // A managed dict can exist even when tp_dictoffset is zero.
            if ((typeFlags & MANAGED_DICT) == 0 && readLongField(typePtr, PyTypeObject__tp_dictoffset) == 0) {
                assert !PythonOptions.detailedAssertionsEnabled() || getNativeDictPtr(inliningTarget, objectPtr) == NULLPTR;
                return null;
            }

            long dictPtr = getNativeDictPtr(inliningTarget, objectPtr);
            if (dictPtr == NULLPTR) {
                return null;
            } else {
                Object dictObject = readObjectNode.read(dictPtr, 0);
                if (dictObject == PNone.NO_VALUE) {
                    createDict.enter(inliningTarget);
                    PDict dict = PFactory.createDict(PythonLanguage.get(inliningTarget));
                    writeObjectNode.write(dictPtr, dict);
                    return dict;
                } else if (dictObject instanceof PDict dict) {
                    return dict;
                } else {
                    CompilerDirectives.transferToInterpreterAndInvalidate();
                    throw PRaiseNode.raiseStatic(inliningTarget, SystemError, ErrorMessages.DICT_MUST_BE_SET_TO_DICT, dictObject);
                }
            }
        } catch (Throwable t) {
            throw CompilerDirectives.shouldNotReachHere(t);
        } finally {
            Reference.reachabilityFence(object);
        }
    }

    private static long getNativeDictPtr(Node inliningTarget, long objectPtr) throws Throwable {
        NativeFunctionPointer callable = CApiContext.getNativeSymbol(inliningTarget, FUN_PY_OBJECT_GET_DICT_PTR);
        return ExternalFunctionInvoker.invokeGETDICTPTRFUN(callable.getAddress(), objectPtr);
    }

    @Fallback
    static PDict doOther(@SuppressWarnings("unused") Object object) {
        return null;
    }

    public static GetDictIfExistsNode getUncached() {
        return GetDictIfExistsNodeGen.getUncached();
    }
}
