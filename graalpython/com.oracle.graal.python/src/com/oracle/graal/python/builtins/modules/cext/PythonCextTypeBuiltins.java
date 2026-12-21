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
package com.oracle.graal.python.builtins.modules.cext;

import static com.oracle.graal.python.annotations.ArgDescriptor.ConstCharPtr;
import static com.oracle.graal.python.annotations.ArgDescriptor.Int;
import static com.oracle.graal.python.annotations.ArgDescriptor.Pointer;
import static com.oracle.graal.python.annotations.ArgDescriptor.PyBufferProcs;
import static com.oracle.graal.python.annotations.ArgDescriptor.PyObject;
import static com.oracle.graal.python.annotations.ArgDescriptor.PyTypeObject;
import static com.oracle.graal.python.annotations.ArgDescriptor.Py_ssize_t;
import static com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiCallPath.Direct;
import static com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiCallPath.Ignored;
import static com.oracle.graal.python.builtins.objects.cext.structs.CFields.PyTypeObject__tp_name;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readPtrField;
import static com.oracle.graal.python.nodes.BuiltinNames.T_BUILTINS;
import static com.oracle.graal.python.nodes.BuiltinNames.T___MAIN__;
import static com.oracle.graal.python.nodes.HiddenAttr.AS_BUFFER;
import static com.oracle.graal.python.nodes.HiddenAttr.METHOD_DEF_PTR;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___DOC__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___MODULE__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___NAME__;
import static com.oracle.graal.python.runtime.PythonContext.NATIVE_NULL;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.NULLPTR;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_OBJECT_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.ArgDescriptor;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiBinaryBuiltinNode;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiBuiltin;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiCallPath;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiUnaryBuiltinNode;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.cext.PythonNativeClass;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiMemberAccessNodes.ReadMemberNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiMemberAccessNodes.WriteMemberNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CExtNodes.EnsurePythonObjectNode;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionNodes;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionNodes.PExternalFunctionWrapper;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionNodes.ToNativeBorrowedNode;
import com.oracle.graal.python.builtins.objects.cext.capi.MethodDescriptorWrapper;
import com.oracle.graal.python.builtins.objects.cext.capi.PyMethodFlags;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTiming;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.CharPtrToPythonNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.NativeToPythonClassInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.NativeToPythonClassNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.NativeToPythonInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.NativeToPythonNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeNewRefNode;
import com.oracle.graal.python.builtins.objects.cext.common.CExtCommonNodes;
import com.oracle.graal.python.builtins.objects.cext.common.CExtCommonNodes.TransformExceptionToNativeNode;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.ReadObjectNode;
import com.oracle.graal.python.builtins.objects.common.DynamicObjectStorage;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetItemNode;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetItemStringKeyNode;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.SetItemNode;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes.GetObjectArrayNode;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.function.PBuiltinFunction;
import com.oracle.graal.python.builtins.objects.getsetdescriptor.GetSetDescriptor;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.object.PythonBuiltinObject;
import com.oracle.graal.python.builtins.objects.referencetype.PReferenceType;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.type.PythonAbstractClass;
import com.oracle.graal.python.builtins.objects.type.PythonClass;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.TypeFlags;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetSubclassesAsArrayNode;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetSubclassesNode;
import com.oracle.graal.python.lib.PyDictSetDefault;
import com.oracle.graal.python.lib.PyUnicodeCheckNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.HiddenAttr;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.SpecialAttributeNames;
import com.oracle.graal.python.nodes.attributes.WriteAttributeToPythonObjectNode;
import com.oracle.graal.python.nodes.call.CallNode;
import com.oracle.graal.python.nodes.function.BuiltinFunctionRootNode;
import com.oracle.graal.python.nodes.object.GetDictIfExistsNode;
import com.oracle.graal.python.nodes.object.SetDictNode;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.nativeaccess.NativeFunctionPointer;
import com.oracle.graal.python.runtime.nativeaccess.NativeMemory;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.storage.MroSequenceStorage;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.nodes.EncapsulatingNodeReference;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.DynamicObject;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleStringBuilder;
import com.oracle.truffle.api.utilities.CyclicAssumption;

public final class PythonCextTypeBuiltins {

    private static final CApiTiming TIMING_TYPE_GETNAME = CApiTiming.create(false, "GraalPyPrivate_Type_GetName");
    private static final CApiTiming TIMING_TYPE_GETMODULENAME = CApiTiming.create(false, "GraalPyPrivate_Type_GetModuleName");
    private static final CApiTiming TIMING_TYPE_GETFULLYQUALIFIEDNAME = CApiTiming.create(false, "GraalPyPrivate_Type_GetFullyQualifiedName");

    @CApiBuiltin(ret = PyObject, args = {PyTypeObject, Int}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonClassNode.class, int.class})
    static long GraalPyPrivate_Type_GetName(long typePointer, int qualified) {
        CompilerAsserts.neverPartOfCompilation();
        CApiTiming.enter();
        try {
            Object type = NativeToPythonClassInternalNode.executeUncached(typePointer);
            Object result = type instanceof PythonManagedClass managed
                            ? PythonContext.get(null).getCApiContext().getNativeTypeMetadata(managed).getName(managed, qualified != 0)
                            : TypeNodes.GetNameNode.executeUncached(type);
            return PythonToNativeInternalNode.executeNewRefUncached(result);
        } finally {
            CApiTiming.exit(TIMING_TYPE_GETNAME);
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyTypeObject}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonClassNode.class})
    static long GraalPyPrivate_Type_GetModuleName(long typePointer) {
        CompilerAsserts.neverPartOfCompilation();
        CApiTiming.enter();
        try {
            Object type = NativeToPythonClassInternalNode.executeUncached(typePointer);
            Object result = type instanceof PythonManagedClass managed
                            ? PythonContext.get(null).getCApiContext().getNativeTypeMetadata(managed).getModuleName(managed)
                            : getNativeTypeModuleName((PythonNativeClass) type);
            return PythonToNativeInternalNode.executeNewRefUncached(result);
        } finally {
            CApiTiming.exit(TIMING_TYPE_GETMODULENAME);
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyTypeObject, Int}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonClassNode.class, int.class})
    static long GraalPyPrivate_Type_GetFullyQualifiedName(long typePointer, int separator) {
        CompilerAsserts.neverPartOfCompilation();
        CApiTiming.enter();
        try {
            Object type = NativeToPythonClassInternalNode.executeUncached(typePointer);
            Object result = type instanceof PythonManagedClass managed
                            ? PythonContext.get(null).getCApiContext().getNativeTypeMetadata(managed).getFullyQualifiedName(managed, separator)
                            : getNativeTypeFullyQualifiedName((PythonNativeClass) type, separator);
            return PythonToNativeInternalNode.executeNewRefUncached(result);
        } finally {
            CApiTiming.exit(TIMING_TYPE_GETFULLYQUALIFIEDNAME);
        }
    }

    private static Object getNativeTypeModuleName(PythonNativeClass type) {
        CompilerAsserts.neverPartOfCompilation();
        if ((type.getFlags() & TypeFlags.HEAPTYPE) != 0) {
            PDict dict = (PDict) ReadObjectNode.getUncached().readFromObj(type, CFields.PyTypeObject__tp_dict);
            Object module = GetItemNode.executeUncached(dict, T___MODULE__);
            if (module == null) {
                throw PRaiseNode.raiseStatic(null, PythonBuiltinClassType.AttributeError, T___MODULE__);
            }
            return module;
        }
        long tpName = readPtrField(type.getPtr(), PyTypeObject__tp_name);
        long dot = NativeMemory.strrchr(tpName, '.');
        if (dot == NULLPTR) {
            return T_BUILTINS;
        }
        TruffleString moduleName = TruffleString.fromNativePointerUncached(tpName, 0, Math.toIntExact(dot - tpName), TruffleString.Encoding.UTF_8, true).switchEncodingUncached(TS_ENCODING);
        PString module = PFactory.createString(PythonLanguage.get(null), moduleName);
        module.intern();
        return PythonContext.get(null).getCApiContext().getPstringInterningCache().intern(module, s -> s);
    }

    private static Object getNativeTypeFullyQualifiedName(PythonNativeClass type, int separator) {
        CompilerAsserts.neverPartOfCompilation();
        if ((type.getFlags() & TypeFlags.HEAPTYPE) == 0) {
            // Static types use the complete tp_name, independent of the requested separator.
            return TypeNodes.GetTpNameNode.executeUncached(type);
        }
        Object qualified = ReadObjectNode.getUncached().readFromObj(type, CFields.PyHeapTypeObject__ht_qualname);
        Object module = getNativeTypeModuleName(type);
        if (!PyUnicodeCheckNode.executeUncached(module)) {
            return qualified;
        }
        TruffleString moduleString = CastToTruffleStringNode.castKnownStringUncached(module);
        if (T_BUILTINS.equalsUncached(moduleString, TS_ENCODING) || T___MAIN__.equalsUncached(moduleString, TS_ENCODING)) {
            return qualified;
        }
        var builder = TruffleStringBuilder.createUTF32();
        builder.appendStringUncached(moduleString);
        builder.appendCodePointUncached(separator);
        builder.appendStringUncached(CastToTruffleStringNode.castKnownStringUncached(qualified));
        return builder.toStringUncached();
    }

    @CApiBuiltin(ret = PyObject, args = {PyTypeObject, PyObject}, call = Direct, retConversion = ToNativeBorrowedNode.class, argConversions = {NativeToPythonClassNode.class,
                    NativeToPythonNode.class})
    @CApiBuiltin(name = "_PyType_LookupRef", ret = PyObject, args = {PyTypeObject, PyObject}, call = Direct, retConversion = PythonToNativeNewRefNode.class, argConversions = {
                    NativeToPythonClassNode.class, NativeToPythonNode.class})
    abstract static class _PyType_Lookup extends CApiBinaryBuiltinNode {
        @Specialization
        Object doGeneric(Object type, Object name,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached CastToTruffleStringNode castToTruffleStringNode,
                        @Cached TypeNodes.GetMroStorageNode getMroStorageNode,
                        @Cached EnsurePythonObjectNode ensureNode,
                        @Cached CStructAccess.ReadObjectNode getNativeDict,
                        @Cached GetDictIfExistsNode getDictIfExistsNode,
                        @Cached DynamicObject.GetNode getNode,
                        @Cached DynamicObject.PutNode putNode,
                        @Cached GetItemStringKeyNode getItem,
                        @Cached SetItemNode setItem) {
            TruffleString key = castToTruffleStringNode.castKnownString(inliningTarget, name);
            MroSequenceStorage mro = getMroStorageNode.execute(inliningTarget, type);
            for (int i = 0; i < mro.length(); i++) {
                PythonAbstractClass cls = mro.getPythonClassItemNormalized(i);
                PDict dict;
                if (cls instanceof PythonAbstractNativeObject nativeCls) {
                    Object dictObj = getNativeDict.readFromObj(nativeCls, CFields.PyTypeObject__tp_dict);
                    if (dictObj instanceof PDict d) {
                        dict = d;
                    } else {
                        continue;
                    }
                } else if (cls instanceof PythonManagedClass managedCls) {
                    dict = getDictIfExistsNode.execute(managedCls);
                } else {
                    throw CompilerDirectives.shouldNotReachHere();
                }
                Object value;
                if (dict == null) {
                    value = getNode.execute((PythonManagedClass) cls, key, null);
                } else {
                    value = getItem.execute(null, inliningTarget, dict, key);
                }
                if (value != null && value != PNone.NO_VALUE) {
                    Object promoted = ensureNode.execute(context, value, false);
                    if (promoted != value) {
                        if (dict == null) {
                            putNode.execute((PythonManagedClass) cls, key, promoted);
                        } else {
                            setItem.execute(null, inliningTarget, dict, key, promoted);
                        }
                        LoopNode.reportLoopCount(inliningTarget, i);
                        return promoted;
                    }
                    LoopNode.reportLoopCount(inliningTarget, i);
                    return value;
                }
            }
            LoopNode.reportLoopCount(inliningTarget, mro.length());
            return NATIVE_NULL;
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyTypeObject, ConstCharPtr}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {
                    NativeToPythonClassNode.class, CharPtrToPythonNode.class})
    abstract static class GraalPyPrivate_Compute_Mro extends CApiBinaryBuiltinNode {

        @Specialization
        @TruffleBoundary
        static Object doIt(PythonNativeClass self, TruffleString className,
                        @Bind Node inliningTarget) {
            PythonAbstractClass[] doSlowPath = TypeNodes.ComputeMroNode.doSlowPath(inliningTarget, self);
            return PFactory.createTuple(PythonLanguage.get(null), new MroSequenceStorage(className, doSlowPath));
        }
    }

    static final class NativeTypeDictStorage extends DynamicObject {
        public NativeTypeDictStorage(Shape shape) {
            super(shape);
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyTypeObject}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonClassNode.class})
    abstract static class GraalPyPrivate_NewTypeDict extends CApiUnaryBuiltinNode {

        @Specialization
        @TruffleBoundary
        static PDict doGeneric(PythonNativeClass nativeClass) {
            PythonLanguage language = PythonLanguage.get(null);
            NativeTypeDictStorage nativeTypeStore = new NativeTypeDictStorage(language.getEmptyShape());
            PDict dict = PFactory.createDict(language, new DynamicObjectStorage(nativeTypeStore));
            HiddenAttr.WriteNode.executeUncached(dict, HiddenAttr.INSTANCESHAPE, language.getShapeForClass(nativeClass));
            return dict;
        }
    }

    @CApiBuiltin(ret = ArgDescriptor.Void, args = {PyTypeObject}, call = Direct, retConversion = void.class, argConversions = {NativeToPythonClassNode.class})
    abstract static class PyType_Modified extends CApiUnaryBuiltinNode {
        @TruffleBoundary
        @Specialization
        static Object doIt(PythonAbstractClass object,
                        @Bind Node inliningTarget,
                        @Cached ReadObjectNode readObjectNode,
                        @Cached GetDictIfExistsNode getDictIfExists,
                        @Cached SetDictNode setDict) {
            if (object instanceof PythonAbstractNativeObject clazz) {
                PythonContext context = PythonContext.get(inliningTarget);
                CyclicAssumption nativeClassStableAssumption = context.getNativeClassStableAssumption(clazz, false);
                if (nativeClassStableAssumption != null) {
                    nativeClassStableAssumption.invalidate("PyType_Modified(\"" + TypeNodes.GetNameNode.executeUncached(clazz).toJavaStringUncached() + "\") called");
                }
                // Reload slots from native, which also invalidates cached slot lookups
                clazz.setTpSlots(TpSlots.fromNative(clazz, context));
                invalidateMroLookup(clazz);
            } else if (object instanceof PythonManagedClass clazz) {
                Object field = readObjectNode.read(clazz.getNativePointer(), CFields.PyTypeObject__tp_dict);
                if (field instanceof PDict dict && dict != getDictIfExists.execute(clazz)) {
                    setDict.execute(inliningTarget, object, dict);
                }
                invalidateMroLookup(clazz);
            }
            return PNone.NO_VALUE;
        }

        public static void invalidateMroLookup(PythonAbstractClass klass) {
            // Note: PyType_Modified should not recompute the slots, just invalidate lookup caches
            PythonAbstractClass[] allSubclasses = GetSubclassesAsArrayNode.executeRecursiveUncached(klass);
            PythonClass.invalidateTypeStableAssumption(klass);
            TpSlots.updateSlotWrappersLookups(klass, allSubclasses);
            MroSequenceStorage mroStorage = TypeNodes.GetMroStorageNode.executeUncached(klass);
            mroStorage.lookupChanged();
            for (PythonAbstractClass subclass : allSubclasses) {
                PythonClass.invalidateTypeStableAssumption(subclass);
                MroSequenceStorage subClassMroStorage = TypeNodes.GetMroStorageNode.executeUncached(subclass);
                subClassMroStorage.lookupChanged();
            }
        }

    }

    @CApiBuiltin(ret = Int, args = {Pointer}, call = Ignored, retConversion = int.class, argConversions = {long.class})
    abstract static class GraalPyPrivate_Trace_Type extends CApiUnaryBuiltinNode {
        private static final TruffleLogger LOGGER = CApiContext.getLogger(GraalPyPrivate_Trace_Type.class);

        @Specialization
        @TruffleBoundary
        int trace(long ptr) {
            LOGGER.fine(() -> PythonUtils.formatJString("Initializing native type %s (ptr = %s)",
                            CStructAccess.ReadCharPtrNode.executeUncached(ptr, PyTypeObject__tp_name),
                            CApiContext.asHex(ptr)));
            return 0;
        }
    }

    /**
     * Similar to {@code type_add_method}, this will either create a
     * {@link PythonBuiltinClassType#PBuiltinClassMethod},
     * {@link PythonBuiltinClassType#PStaticmethod}, or
     * {@link PythonBuiltinClassType#PBuiltinFunction}.
     *
     * @param language The Python language instance.
     * @param methodDefPtr The native
     *            {@link com.oracle.graal.python.builtins.objects.cext.structs.CStructs#PyMethodDef}
     *            struct.
     * @param name The name of the attribute.
     * @param methPtr The native function pointer ({@code PyCFunction}).
     * @param flags The method flags (i.e. {@code methodDef->flags}).
     * @param type The enclosing type.
     * @param doc The doc string (usually a
     * @return
     */
    private static PythonBuiltinObject typeAddMethod(PythonLanguage language, long methodDefPtr, TruffleString name, long methPtr, int flags, Object type, Object doc) {
        assert doc == PNone.NO_VALUE || doc instanceof TruffleString;
        PBuiltinFunction func = MethodDescriptorWrapper.createWrapperFunction(language, name, methPtr, type, flags);
        if (func != null) {
            WriteAttributeToPythonObjectNode.executeUncached(func, T___NAME__, name);
            CFunctionDocUtils.writeDocAndTextSignature(func, name, doc, flags);
        }
        if (PyMethodFlags.isMethClass(flags)) {
            if (PyMethodFlags.isMethStatic(flags)) {
                assert func == null;
                throw PRaiseNode.raiseStatic(EncapsulatingNodeReference.getCurrent().get(), PythonBuiltinClassType.ValueError, ErrorMessages.METHOD_CANNOT_BE_BOTH_CLASS_AND_STATIC);
            }
            assert func != null;
            return PFactory.createBuiltinClassmethodFromCallableObj(language, func);
        } else if (PyMethodFlags.isMethStatic(flags)) {
            return PFactory.createStaticmethodFromCallableObj(language, func);
        }
        HiddenAttr.WriteLongNode.executeUncached(func, METHOD_DEF_PTR, methodDefPtr);
        return func;
    }

    @CApiBuiltin(ret = Int, args = {Pointer, PyTypeObject, PyObject, ConstCharPtr, Pointer, Int,
                    ConstCharPtr}, call = Ignored, retConversion = int.class, argConversions = {long.class, NativeToPythonClassNode.class, NativeToPythonNode.class,
                                    CharPtrToPythonNode.class, long.class, int.class, CharPtrToPythonNode.class})
    public static int GraalPyPrivate_Type_AddFunctionToType(long methodDefPtr, long typeRaw, long dictRaw, long nameRaw, long cfunc, int flags, long docRaw) {
        CompilerAsserts.neverPartOfCompilation();
        try {
            Object type = NativeToPythonClassInternalNode.executeUncached(typeRaw);
            Object dict = NativeToPythonInternalNode.executeUncached(dictRaw, false);
            TruffleString name = (TruffleString) CharPtrToPythonNode.executeUncached(nameRaw);
            Object doc = CharPtrToPythonNode.executeUncached(docRaw);
            assert doc == PNone.NO_VALUE || doc instanceof TruffleString;
            Object func = typeAddMethod(PythonLanguage.get(null), methodDefPtr, name, cfunc, flags, type, doc);
            PyDictSetDefault.executeUncached(dict, name, func);
            return 0;
        } catch (PException t) {
            TransformExceptionToNativeNode.executeUncached(t);
            return -1;
        }
    }

    @CApiBuiltin(ret = Int, args = {PyTypeObject}, call = Ignored, retConversion = int.class, argConversions = {NativeToPythonClassNode.class})
    public static int GraalPyPrivate_Type_AddOperators(long type) {
        CompilerAsserts.neverPartOfCompilation();
        try {
            Object clazz = NativeToPythonClassInternalNode.executeUncached(type);
            if (clazz instanceof PythonAbstractNativeObject nativeClass) {
                TpSlots.addOperatorsToNative(nativeClass);
                return 0;
            }
        } catch (PException t) {
            TransformExceptionToNativeNode.executeUncached(t);
        }
        return -1;
    }

    @CApiBuiltin(ret = Int, args = {PyTypeObject, PyObject, ConstCharPtr, Int, Py_ssize_t, Int,
                    ConstCharPtr}, call = CApiCallPath.Ignored, retConversion = int.class, argConversions = {long.class, long.class, long.class, int.class, long.class, int.class, long.class})
    @TruffleBoundary
    public static int GraalPyPrivate_Type_AddMember(long clazzPtr, long tpDictPtr, long memberNamePtr, int memberType, long offset, int canSet, long memberDocPtr) {
        Object clazz = NativeToPythonClassInternalNode.executeUncached(clazzPtr);
        PDict tpDict = (PDict) NativeToPythonInternalNode.executeUncached(tpDictPtr, false);
        TruffleString memberName = (TruffleString) CharPtrToPythonNode.executeUncached(memberNamePtr);
        Object memberDoc = memberDocPtr == NULLPTR ? PNone.NO_VALUE : CharPtrToPythonNode.executeUncached(memberDocPtr);
        return addMember(clazz, tpDict, memberName, memberType, offset, canSet, memberDoc);
    }

    @TruffleBoundary
    public static int addMember(Object clazz, PDict tpDict, TruffleString memberName, int memberType, long offset, int canSet, Object memberDoc) {
        // note: 'doc' may be NULL; in this case, we would store 'None'
        PythonLanguage language = PythonLanguage.get(null);
        PBuiltinFunction getterObject = ReadMemberNode.createBuiltinFunction(language, clazz, memberName, memberType, (int) offset);

        Object setterObject = null;
        if (canSet != 0) {
            setterObject = WriteMemberNode.createBuiltinFunction(language, clazz, memberName, memberType, (int) offset);
        }

        // create member descriptor
        GetSetDescriptor memberDescriptor = PFactory.createMemberDescriptor(language, getterObject, setterObject, memberName, clazz);
        WriteAttributeToPythonObjectNode.getUncached().execute(memberDescriptor, SpecialAttributeNames.T___DOC__, memberDoc);

        // add member descriptor to tp_dict
        PyDictSetDefault.executeUncached(tpDict, memberName, memberDescriptor);
        return 0;
    }

    @CApiBuiltin(ret = Int, args = {PyTypeObject, PyObject, ConstCharPtr, Pointer, Pointer, ConstCharPtr, Pointer}, call = Ignored, retConversion = int.class, argConversions = {
                    long.class, long.class, long.class, long.class, long.class, long.class, long.class})
    static int GraalPyPrivate_Type_AddGetSet(long clsPtr, long dictPtr, long namePtr, long getter, long setter, long docPtr, long closure) {
        Object cls = NativeToPythonClassInternalNode.executeUncached(clsPtr);
        PDict dict = (PDict) NativeToPythonInternalNode.executeUncached(dictPtr, false);
        TruffleString name = (TruffleString) CharPtrToPythonNode.executeUncached(namePtr);
        Object doc = docPtr == NULLPTR ? PNone.NO_VALUE : CharPtrToPythonNode.executeUncached(docPtr);
        return addGetSet(cls, dict, name, getter, setter, doc, closure);
    }

    public static int addGetSet(Object cls, PDict dict, TruffleString name, long getter, long setter, Object doc, long closure) {
        GetSetDescriptor descr = createGetSet(name, cls, getter, setter, doc, closure);
        PyDictSetDefault.executeUncached(dict, name, descr);
        return 0;
    }

    @TruffleBoundary
    public static GetSetDescriptor createGetSet(TruffleString name, Object cls, long getter, long setter, Object doc, long closure) {
        // note: 'doc' may be NULL; in this case, we would store 'None'
        PBuiltinFunction get = null;
        PythonLanguage language = PythonLanguage.get(null);
        if (getter != NULLPTR) {
            BuiltinFunctionRootNode getterRoot = getterRootNode(name, language);
            NativeFunctionPointer getterFun = CExtCommonNodes.bindFunctionPointer(getter, PExternalFunctionWrapper.GETTER);
            get = PFactory.createBuiltinFunction(language, name, cls, EMPTY_OBJECT_ARRAY, ExternalFunctionNodes.createKwDefaults(getterFun, closure), 0, getterRoot);
        }

        PBuiltinFunction set = null;
        boolean hasSetter = setter != NULLPTR;
        if (hasSetter) {
            BuiltinFunctionRootNode setterRoot = setterRootNode(name, language);
            NativeFunctionPointer setterFun = CExtCommonNodes.bindFunctionPointer(setter, PExternalFunctionWrapper.SETTER);
            set = PFactory.createBuiltinFunction(language, name, cls, EMPTY_OBJECT_ARRAY, ExternalFunctionNodes.createKwDefaults(setterFun, closure), 0, setterRoot);
        }

        GetSetDescriptor descriptor = PFactory.createGetSetDescriptor(language, get, set, name, cls, hasSetter);
        WriteAttributeToPythonObjectNode.executeUncached(descriptor, T___DOC__, doc);
        return descriptor;
    }

    @TruffleBoundary
    private static BuiltinFunctionRootNode getterRootNode(TruffleString name, PythonLanguage lang) {
        return PExternalFunctionWrapper.getOrCreateRootNode(PExternalFunctionWrapper.GETTER, lang, name);
    }

    @TruffleBoundary
    private static BuiltinFunctionRootNode setterRootNode(TruffleString name, PythonLanguage lang) {
        return PExternalFunctionWrapper.getOrCreateRootNode(PExternalFunctionWrapper.SETTER, lang, name);
    }

    @CApiBuiltin(ret = ArgDescriptor.Void, args = {PyTypeObject, PyBufferProcs}, call = Ignored, retConversion = void.class, argConversions = {NativeToPythonClassNode.class, long.class})
    abstract static class GraalPyPrivate_Type_SetBufferProcs extends CApiBinaryBuiltinNode {

        @Specialization
        static Object setBuiltinClassType(PythonBuiltinClassType clazz, long bufferProcs,
                        @Bind Node inliningTarget,
                        @Shared @Cached HiddenAttr.WriteLongNode writeAttrNode) {
            writeAttrNode.execute(inliningTarget, PythonContext.get(inliningTarget).lookupType(clazz), AS_BUFFER, bufferProcs);
            return PNone.NO_VALUE;
        }

        @Specialization(guards = "isPythonClass(object)")
        static Object set(PythonAbstractObject object, long bufferProcs,
                        @Bind Node inliningTarget,
                        @Shared @Cached HiddenAttr.WriteLongNode writeAttrNode) {
            writeAttrNode.execute(inliningTarget, object, AS_BUFFER, bufferProcs);
            return PNone.NO_VALUE;
        }

    }

    @CApiBuiltin(ret = Int, args = {PyTypeObject, PyTypeObject, PyObject}, call = Ignored, retConversion = int.class, argConversions = {long.class, long.class, long.class})
    @TruffleBoundary
    public static int GraalPyPrivate_Type_AddSubclass(long basePtr, long typePtr, long keyPtr) {
        PythonAbstractClass base = PythonAbstractClass.cast(NativeToPythonClassInternalNode.executeUncached(basePtr));
        Object type = NativeToPythonInternalNode.executeUncached(typePtr, false);
        Object key = NativeToPythonInternalNode.executeUncached(keyPtr, false);
        // Creating the weakref can trigger GC and change the base's registry.
        PReferenceType ref = (PReferenceType) CallNode.executeUncached(PythonBuiltinClassType.PReferenceType, type);
        PDict subclasses = GetSubclassesNode.executeUncached(base);
        if (subclasses == null) {
            subclasses = PFactory.createDict(PythonLanguage.get(null));
            CStructAccess.writePtrField(basePtr, CFields.PyTypeObject__tp_subclasses, PythonToNativeInternalNode.executeNewRefUncached(subclasses));
        }
        GetSubclassesNode.drainQueue(subclasses);
        subclasses.setItem(key, ref);
        return 0;
    }

    @CApiBuiltin(ret = ArgDescriptor.Void, args = {Pointer, Int}, call = Ignored, retConversion = void.class, argConversions = {long.class, int.class})
    public static void GraalPyPrivate_Type_NotifyDealloc(long ptr, int typeLookupIdx) {
        assert CStructAccess.readIntField(ptr, CFields.PyTypeObject__tp_version_tag) == typeLookupIdx;
        unlinkNativeSubclass(ptr);
        if (typeLookupIdx != 0) {
            CApiTransitions.nativeTypeLookupRemove(PythonContext.get(null).handleContext, ptr, typeLookupIdx);
        }
    }

    private static void unlinkNativeSubclass(long ptr) {
        // Read the bases without converting the dying type to a managed object.
        Object bases = ReadObjectNode.getUncached().read(ptr, CFields.PyTypeObject__tp_bases);
        if (bases == PNone.NO_VALUE) {
            return;
        }
        Object key = ptr >= 0 ? ptr : PFactory.createInt(PythonLanguage.get(null), PInt.longToUnsignedBigInteger(ptr));
        for (Object base : GetObjectArrayNode.executeUncached(bases)) {
            PDict subclasses = GetSubclassesNode.executeUncached(PythonAbstractClass.cast(base));
            if (subclasses != null) {
                GetSubclassesNode.drainQueue(subclasses);
                subclasses.delItem(key);
            }
        }
    }
}
