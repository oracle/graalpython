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

import static com.oracle.graal.python.builtins.objects.cext.capi.CApiContext.USE_PINNED_NATIVE_COMPANIONS;

import static com.oracle.graal.python.annotations.ArgDescriptor.ConstCharPtr;
import static com.oracle.graal.python.annotations.ArgDescriptor.Int;
import static com.oracle.graal.python.annotations.ArgDescriptor.Pointer;
import static com.oracle.graal.python.annotations.ArgDescriptor.PyObject;
import static com.oracle.graal.python.annotations.ArgDescriptor.PyObjectConstPtr;
import static com.oracle.graal.python.annotations.ArgDescriptor.PyObjectPtr;
import static com.oracle.graal.python.annotations.ArgDescriptor.PyThreadState;
import static com.oracle.graal.python.annotations.ArgDescriptor.PyVarObject;
import static com.oracle.graal.python.annotations.ArgDescriptor.Py_hash_t;
import static com.oracle.graal.python.annotations.ArgDescriptor.Py_ssize_t;
import static com.oracle.graal.python.annotations.ArgDescriptor.Void;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.NotImplementedError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.TypeError;
import static com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiCallPath.Direct;
import static com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiCallPath.Ignored;
import static com.oracle.graal.python.builtins.objects.ints.PInt.intValue;
import static com.oracle.graal.python.builtins.objects.object.PythonObject.IMMORTAL_REFCNT;
import static com.oracle.graal.python.nodes.ErrorMessages.UNHASHABLE_TYPE_P;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T___BYTES__;
import static com.oracle.graal.python.nodes.StringLiterals.T_JAVA;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.NULLPTR;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.POINTER_SIZE;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.readPtrArrayElement;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.writePtr;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;

import java.io.PrintWriter;
import java.lang.ref.Reference;
import java.util.logging.Level;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApi5BuiltinNode;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiBinaryBuiltinNode;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiBuiltin;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiNullaryBuiltinNode;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiQuaternaryBuiltinNode;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiTernaryBuiltinNode;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiUnaryBuiltinNode;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CastArgsNode;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CastKwargsNode;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PNotImplemented;
import com.oracle.graal.python.builtins.objects.bytes.BytesNodes;
import com.oracle.graal.python.builtins.objects.bytes.BytesUtils;
import com.oracle.graal.python.builtins.objects.bytes.PBytes;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.CExtNodes.EnsurePythonObjectNode;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionNodes.ToPythonStringNode;
import com.oracle.graal.python.builtins.objects.cext.capi.PinnedGraalPyObject;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTiming;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.CharPtrToPythonNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.CharPtrToPythonStrictNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandleContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.NativeToPythonInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.NativeToPythonNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonObjectReference;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeNewRefNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.UpdateHandleTableReferenceNode;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.function.PBuiltinFunction;
import com.oracle.graal.python.builtins.objects.function.PKeyword;
import com.oracle.graal.python.builtins.objects.object.ObjectBuiltins.GetAttributeNode;
import com.oracle.graal.python.builtins.objects.object.ObjectBuiltins.SetattrNode;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.lib.PyBytesCheckNode;
import com.oracle.graal.python.lib.PyLongCheckNode;
import com.oracle.graal.python.lib.PyObjectAsFileDescriptor;
import com.oracle.graal.python.lib.PyObjectAsciiAsObjectNode;
import com.oracle.graal.python.lib.PyObjectCallMethodObjArgs;
import com.oracle.graal.python.lib.PyObjectDelItem;
import com.oracle.graal.python.lib.PyObjectDir;
import com.oracle.graal.python.lib.PyObjectFormat;
import com.oracle.graal.python.lib.PyObjectGetAIter;
import com.oracle.graal.python.lib.PyObjectGetAttr;
import com.oracle.graal.python.lib.PyObjectGetAttrO;
import com.oracle.graal.python.lib.PyObjectGetIter;
import com.oracle.graal.python.lib.PyObjectGetMethod;
import com.oracle.graal.python.lib.PyObjectGetMethodNodeGen;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.lib.PyObjectIsInstanceNode;
import com.oracle.graal.python.lib.PyObjectIsSubclassNode;
import com.oracle.graal.python.lib.PyObjectIsTrueNode;
import com.oracle.graal.python.lib.PyObjectLookupAttr;
import com.oracle.graal.python.lib.PyObjectLookupAttrO;
import com.oracle.graal.python.lib.PyObjectReprAsObjectNode;
import com.oracle.graal.python.lib.PyObjectSetAttr;
import com.oracle.graal.python.lib.PyObjectSetItem;
import com.oracle.graal.python.lib.PyObjectStrAsObjectNode;
import com.oracle.graal.python.lib.PyTupleCheckNode;
import com.oracle.graal.python.nodes.BuiltinNames;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.StringLiterals;
import com.oracle.graal.python.nodes.argument.keywords.ExpandKeywordStarargsNode;
import com.oracle.graal.python.nodes.builtins.TupleNodes.GetTupleStorage;
import com.oracle.graal.python.nodes.builtins.TupleNodesFactory.GetTupleStorageNodeGen;
import com.oracle.graal.python.nodes.call.BoundDescriptor;
import com.oracle.graal.python.nodes.call.CallNode;
import com.oracle.graal.python.nodes.call.special.CallUnaryMethodNode;
import com.oracle.graal.python.nodes.call.special.LookupSpecialMethodNode;
import com.oracle.graal.python.nodes.object.DescriptorCheckNodeGen;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.nodes.object.GetOrCreateDictNode;
import com.oracle.graal.python.nodes.object.IsNode;
import com.oracle.graal.python.nodes.util.CannotCastException;
import com.oracle.graal.python.nodes.util.CastToJavaStringNode;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.runtime.PosixSupport;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.PSequence;
import com.oracle.graal.python.runtime.sequence.storage.ArrayBasedSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.EmptySequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.NativeSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

public abstract class PythonCextObjectBuiltins {

    private PythonCextObjectBuiltins() {
    }

    private static final CApiTiming TIMING_GRAALPYPRIVATE_NOTIFYREFCOUNT = CApiTiming.create(false, "GraalPyPrivate_NotifyRefCount");

    @CApiBuiltin(ret = Void, args = {Pointer, Py_ssize_t}, call = Ignored, acquireGil = false, canRaise = false, retConversion = void.class, argConversions = {long.class, long.class})
    static void GraalPyPrivate_NotifyRefCount(long pointer, long refCount) {
        assert PythonContext.get(null).ownsGil();
        CApiTiming.enter();
        try {
            assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
            assert !HandlePointerConverter.pointsToPyIntHandle(pointer);
            assert !HandlePointerConverter.pointsToPyFloatHandle(pointer);
            assert CApiTransitions.readNativeRefCount(HandlePointerConverter.pointerToStub(pointer)) == refCount;
            assert PinnedGraalPyObject.verifyRefcount(pointer, refCount);
            // refcounting on an immortal object should be a NOP
            assert refCount != PythonObject.IMMORTAL_REFCNT;
            HandleContext handleContext = PythonContext.get(null).handleContext;
            int hti = CStructAccess.readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
            /*
             * The handle table index may be 0. This means that the managed object was already
             * collected but the native companion was still not freed because its refcount was not
             * 0. This can happen if the object is a GC object. For more explanation, see
             * 'CApiTransitions.pollReferenceQueue' (in the branch where
             * 'CFields.GraalPyObject__handle_table_index' is set to 0).
             */
            if (USE_PINNED_NATIVE_COMPANIONS || hti != 0) {
                UpdateHandleTableReferenceNode.executeUncached(handleContext, pointer, hti, refCount);
            }
        } finally {
            CApiTiming.exit(TIMING_GRAALPYPRIVATE_NOTIFYREFCOUNT);
        }
    }

    @CApiBuiltin(ret = Void, args = {Pointer, Int}, call = Ignored, retConversion = void.class, argConversions = {long.class, int.class})
    abstract static class GraalPyPrivate_BulkNotifyRefCount extends CApiBinaryBuiltinNode {

        @Specialization
        static Object doLong(long arrayPointer, int len,
                        @Bind Node inliningTarget,
                        @Shared @Cached UpdateHandleTableReferenceNode updateRefNode,
                        @Shared @Cached NativeToPythonInternalNode nativeToPythonNode) {

            /*
             * It may happen that due to several inc- and decrefs applied to a borrowed reference,
             * that the same pointer is in the list several times. To avoid crashes, we do the
             * processing in two phases: first, we resolve the pointers to objects and second, we
             * update the reference counts. In this way, we avoid that a reference is made weak when
             * processed the first time and may then be invalid if processed the second time.
             */
            long[] pointers = new long[len];
            Object[] resolved = new Object[len];
            for (int i = 0; i < resolved.length; i++) {
                long elem = readPtrArrayElement(arrayPointer, i);
                pointers[i] = elem;
                resolved[i] = nativeToPythonNode.execute(inliningTarget, elem);
            }
            LoopNode.reportLoopCount(inliningTarget, resolved.length);
            HandleContext handleContext = PythonContext.get(inliningTarget).handleContext;
            for (int i = 0; i < resolved.length; i++) {
                long refCount = CApiTransitions.readNativeRefCount(pointers[i]);
                assert PinnedGraalPyObject.verifyRefcount(pointers[i], refCount);
                // refcounting on an immortal object should be a NOP
                assert refCount != PythonObject.IMMORTAL_REFCNT;
                int hti = CStructAccess.readIntField(pointers[i], CFields.GraalPyObject__handle_table_index__i);
                /*
                 * The handle table index may be 0. This means that the managed object was already
                 * collected but the native companion was still not freed because its refcount was
                 * not 0. This can happen if the object is a GC object. For more explanation, see
                 * 'CApiTransitions.pollReferenceQueue' (in the branch where
                 * 'CFields.GraalPyObject__handle_table_index' is set to 0).
                 */
                if (USE_PINNED_NATIVE_COMPANIONS || hti != 0) {
                    updateRefNode.execute(inliningTarget, handleContext, pointers[i], hti, refCount);
                }
            }
            LoopNode.reportLoopCount(inliningTarget, resolved.length);
            Reference.reachabilityFence(resolved);
            return PNone.NO_VALUE;
        }

    }

    @CApiBuiltin(ret = PyObject, args = {PyObject, PyObject, PyObject, Int}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class,
                    NativeToPythonNode.class, NativeToPythonNode.class, int.class})
    abstract static class GraalPyPrivate_Object_Call1 extends CApiQuaternaryBuiltinNode {
        @Specialization
        static Object doGeneric(Object callable, Object argsObj, Object kwargsObj, int singleArg,
                        @Bind Node inliningTarget,
                        @Cached CastArgsNode castArgsNode,
                        @Cached CastKwargsNode castKwargsNode,
                        @Cached CallNode callNode) {

            Object[] args;
            if (singleArg != 0) {
                args = new Object[]{argsObj};
            } else {
                args = castArgsNode.execute(null, inliningTarget, argsObj);
            }
            PKeyword[] keywords = castKwargsNode.execute(inliningTarget, kwargsObj);
            return callNode.execute(null, callable, args, keywords);
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject, PyObject, PyObjectConstPtr, Py_ssize_t}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {
                    NativeToPythonNode.class, NativeToPythonNode.class, long.class, long.class})
    abstract static class GraalPyPrivate_Object_CallMethodObjArgs extends CApiQuaternaryBuiltinNode {

        @Specialization
        static Object doMethod(Object receiver, Object methodName, long argsArray, long nargs,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetAttrO getAnyAttributeNode,
                        @Cached CStructAccess.ReadObjectNode readNode,
                        @Cached CallNode callNode) {

            Object method = getAnyAttributeNode.execute(null, inliningTarget, receiver, methodName);
            Object[] args = readNode.readPyObjectArray(argsArray, (int) nargs);
            return callNode.executeWithoutFrame(method, args);
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject, PyObjectConstPtr, Py_ssize_t, PyObject, PyObjectPtr}, call = Ignored, retConversion = int.class, argConversions = {
                    ToPythonStringNode.class, NativeToPythonNode.class, long.class, long.class, NativeToPythonNode.class, long.class})
    static int GraalPyPrivate_Object_VectorcallMethod(long methodNamePtr, long receiverPtr, long argsArray, long nargs, long kwnamesPtr, long resultPointer) {
        TruffleString methodName = CastToTruffleStringNode.castKnownStringUncached(NativeToPythonInternalNode.executeUncached(methodNamePtr, false));
        Object receiver = NativeToPythonInternalNode.executeUncached(receiverPtr, false);
        long resultPointerValue = NULLPTR;
        try {
            Object callable = PyObjectGetMethodNodeGen.getUncached().execute(null, null, receiver, methodName);
            boolean isBound = callable instanceof BoundDescriptor;
            if (isBound) {
                callable = ((BoundDescriptor) callable).descriptor;
            } else if (callable instanceof PBuiltinFunction builtinFunction) {
                /*
                 * Builtin implementations may rely on descriptor binding to validate the receiver.
                 * Perform that check without binding or repeating the attribute lookup.
                 */
                Object enclosingType = builtinFunction.getEnclosingType();
                if (enclosingType != null) {
                    DescriptorCheckNodeGen.getUncached().execute(null, enclosingType, builtinFunction.getName(), receiver);
                }
            }
            if (!isBound && callable instanceof PythonAbstractNativeObject) {
                resultPointerValue = PythonToNativeInternalNode.executeNewRefUncached(callable);
                return 1;
            }
            Object[] args = readArguments(argsArray, (int) nargs, receiver, isBound);

            PKeyword[] keywords;
            if (kwnamesPtr == NULLPTR) {
                keywords = PKeyword.EMPTY_KEYWORDS;
            } else {
                Object keywordNames = NativeToPythonInternalNode.executeUncached(kwnamesPtr, false);
                SequenceStorage storage = GetTupleStorageNodeGen.getUncached().execute(null, keywordNames);
                int kwcount = storage.length();
                Object[] kwValues = CStructAccess.ReadObjectNode.getUncached().readPyObjectArray(argsArray, kwcount, (int) nargs);
                keywords = new PKeyword[kwcount];
                for (int i = 0; i < kwcount; i++) {
                    TruffleString name = CastToTruffleStringNode.executeUncached(SequenceStorageNodes.GetItemScalarNode.executeUncached(storage, i));
                    keywords[i] = new PKeyword(name, kwValues[i]);
                }
            }
            Object result = CallNode.executeUncached(callable, args, keywords);
            resultPointerValue = PythonToNativeInternalNode.executeNewRefUncached(result);
            return 0;
        } catch (CannotCastException e) {
            // PyVectorcall_NARGS cannot exceed Py_ssize_t, and GraalPy arrays are int-sized.
            throw CompilerDirectives.shouldNotReachHere(e);
        } finally {
            writePtr(resultPointer, resultPointerValue);
        }
    }

    private static Object[] readArguments(long argsArray, int nargs, Object receiver, boolean isBound) {
        if (isBound) {
            return CStructAccess.ReadObjectNode.getUncached().readPyObjectArray(argsArray, nargs);
        }
        Object[] args = new Object[nargs + 1];
        args[0] = receiver;
        for (int i = 0; i < nargs; i++) {
            args[i + 1] = CStructAccess.ReadObjectNode.getUncached().read(argsArray, i * POINTER_SIZE);
        }
        return args;
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject, ConstCharPtr, PyObject, Int}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {
                    NativeToPythonNode.class, CharPtrToPythonNode.class, NativeToPythonNode.class, int.class})
    abstract static class GraalPyPrivate_Object_CallMethod1 extends CApiQuaternaryBuiltinNode {
        @Specialization
        static Object doGeneric(Object receiver, TruffleString methodName, Object argsObj, int singleArg,
                        @Bind Node inliningTarget,
                        @Cached PyObjectCallMethodObjArgs callMethod,
                        @Cached CastArgsNode castArgsNode) {

            Object[] args;
            if (singleArg != 0) {
                args = new Object[]{argsObj};
            } else {
                args = castArgsNode.execute(null, inliningTarget, argsObj);
            }
            return callMethod.execute(null, inliningTarget, receiver, methodName, args);
        }
    }

    // directly called without landing function
    @CApiBuiltin(ret = PyObject, args = {PyThreadState, PyObject, PyObjectConstPtr, Py_ssize_t, PyObject}, call = Direct, retConversion = PythonToNativeNewRefNode.class, argConversions = {
                    long.class, NativeToPythonNode.class, long.class, long.class, NativeToPythonNode.class})
    abstract static class _PyObject_MakeTpCall extends CApi5BuiltinNode {

        private static final TruffleLogger LOGGER = CApiContext.getLogger(_PyObject_MakeTpCall.class);

        @Specialization
        static Object doGeneric(@SuppressWarnings("unused") long threadState, Object callable, long argsArray, long nargs, Object kwargs,
                        @Cached CStructAccess.ReadObjectNode readNode,
                        @Bind Node inliningTarget,
                        @Cached CStructAccess.ReadObjectNode readKwNode,
                        @Cached ExpandKeywordStarargsNode castKwargsNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItemScalarNode,
                        @Cached CallNode callNode,
                        @Cached GetTupleStorage getTupleStorage,
                        @Cached PyTupleCheckNode tupleCheckNode,
                        @Cached CastToTruffleStringNode castToTruffleStringNode) {
            try {
                if (LOGGER.isLoggable(Level.FINE)) {
                    logCallableType(callable);
                }

                Object[] args = readNode.readPyObjectArray(argsArray, (int) nargs);
                PKeyword[] keywords;
                if (kwargs instanceof PNone) {
                    keywords = PKeyword.EMPTY_KEYWORDS;
                } else if (kwargs instanceof PDict) {
                    keywords = castKwargsNode.execute(inliningTarget, kwargs);
                } else if (tupleCheckNode.execute(inliningTarget, kwargs)) {
                    // We have a tuple with kw names and an array with kw values
                    SequenceStorage storage = getTupleStorage.execute(inliningTarget, kwargs);
                    int kwcount = storage.length();
                    Object[] kwValues = readKwNode.readPyObjectArray(argsArray, kwcount, (int) nargs);
                    keywords = new PKeyword[kwcount];
                    for (int i = 0; i < kwcount; i++) {
                        TruffleString name = castToTruffleStringNode.execute(inliningTarget, getItemScalarNode.execute(inliningTarget, storage, i));
                        keywords[i] = new PKeyword(name, kwValues[i]);
                    }
                    LoopNode.reportLoopCount(inliningTarget, kwcount);
                } else {
                    throw CompilerDirectives.shouldNotReachHere("_PyObject_MakeTpCall: keywords must be NULL, a tuple or a dict");
                }
                return callNode.execute(null, callable, args, keywords);
            } catch (CannotCastException e) {
                // I think we can just assume that there won't be more than
                // Integer.MAX_VALUE arguments.
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }

        @TruffleBoundary
        private static void logCallableType(Object callable) {
            Object type = GetClassNode.executeUncached(callable);
            LOGGER.fine(TypeNodes.GetNameNode.executeUncached(type).toJavaStringUncached());
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject}, call = Direct, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class})
    abstract static class PyObject_Str extends CApiUnaryBuiltinNode {
        @Specialization(guards = "!isNoValue(obj)")
        Object doGeneric(Object obj,
                        @Bind Node inliningTarget,
                        @Cached PyObjectStrAsObjectNode strNode) {
            return strNode.execute(inliningTarget, obj);
        }

        @Specialization(guards = "isNoValue(obj)")
        static TruffleString asciiNone(@SuppressWarnings("unused") PNone obj) {
            return StringLiterals.T_NULL_RESULT;
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject}, call = Direct, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class})
    abstract static class PyObject_Repr extends CApiUnaryBuiltinNode {
        @Specialization(guards = "!isNoValue(obj)")
        Object doGeneric(Object obj,
                        @Bind Node inliningTarget,
                        @Cached PyObjectReprAsObjectNode reprNode) {
            return reprNode.execute(null, inliningTarget, obj);
        }

        @Specialization(guards = "isNoValue(obj)")
        static TruffleString asciiNone(@SuppressWarnings("unused") PNone obj) {
            return StringLiterals.T_NULL_RESULT;
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject}, call = Direct, retConversion = int.class, argConversions = {NativeToPythonNode.class, NativeToPythonNode.class})
    abstract static class PyObject_DelItem extends CApiBinaryBuiltinNode {
        @Specialization
        static Object doGeneric(Object obj, Object k,
                        @Bind Node inliningTarget,
                        @Cached PyObjectDelItem delNode) {
            delNode.execute(null, inliningTarget, obj, k);
            return 0;
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject, PyObject}, call = Direct, retConversion = int.class, argConversions = {NativeToPythonNode.class, NativeToPythonNode.class,
                    NativeToPythonNode.class})
    abstract static class PyObject_SetItem extends CApiTernaryBuiltinNode {
        @Specialization
        static Object doGeneric(Object obj, Object k, Object v,
                        @Bind Node inliningTarget,
                        @Cached PyObjectSetItem setItemNode) {
            setItemNode.execute(null, inliningTarget, obj, k, v);
            return 0;
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject}, call = Direct, retConversion = int.class, argConversions = {NativeToPythonNode.class, NativeToPythonNode.class})
    abstract static class PyObject_IsInstance extends CApiBinaryBuiltinNode {
        @Specialization
        static int doGeneric(Object obj, Object typ,
                        @Cached PyObjectIsInstanceNode isInstanceNode) {
            return intValue(isInstanceNode.execute(null, obj, typ));
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject}, call = Direct, retConversion = int.class, argConversions = {NativeToPythonNode.class, NativeToPythonNode.class})
    abstract static class PyObject_IsSubclass extends CApiBinaryBuiltinNode {
        @Specialization
        static int doGeneric(Object obj, Object typ,
                        @Cached PyObjectIsSubclassNode isSubclassNode) {
            return intValue(isSubclassNode.execute(null, obj, typ));
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject}, call = Direct, retConversion = int.class, argConversions = {NativeToPythonNode.class})
    abstract static class PyObject_AsFileDescriptor extends CApiUnaryBuiltinNode {
        @Specialization
        static Object asFileDescriptor(Object obj,
                        @Bind Node inliningTarget,
                        @Cached PyLongCheckNode longCheckNode,
                        @Cached TruffleString.EqualNode eqNode,
                        @Cached PyObjectAsFileDescriptor asFileDescriptorNode,
                        @Cached PRaiseNode raiseNode) {
            if (!longCheckNode.execute(inliningTarget, obj)) {
                PosixSupport posixSupport = PythonContext.get(inliningTarget).getPosixSupport();
                if (eqNode.execute(T_JAVA, posixSupport.getBackend(), TS_ENCODING)) {
                    /*
                     * For non Python 'int' objects, we refuse to hand out the fileno field when
                     * using the emulated Posix backend, because it is likely a fake.
                     */
                    throw raiseNode.raise(inliningTarget, NotImplementedError, ErrorMessages.S_NOT_SUPPORTED_ON_JAVA_POSIX_BACKEND, "PyObject_AsFileDescriptor");
                }
            }
            return asFileDescriptorNode.execute(null, inliningTarget, obj);
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject, PyObject}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class,
                    NativeToPythonNode.class})
    abstract static class GraalPyPrivate_Object_GenericGetAttr extends CApiBinaryBuiltinNode {
        @Specialization
        static Object getAttr(Object obj, Object attr,
                        @Cached GetAttributeNode getAttrNode) {
            return getAttrNode.execute(null, obj, attr);
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject, PyObject}, call = Ignored, retConversion = int.class, argConversions = {NativeToPythonNode.class, NativeToPythonNode.class,
                    NativeToPythonNode.class})
    abstract static class GraalPyPrivate_Object_GenericSetAttr extends CApiTernaryBuiltinNode {
        @Specialization
        static int setAttr(Object obj, Object attr, Object value,
                        @Cached SetattrNode setAttrNode) {
            setAttrNode.execute(null, obj, attr, value);
            return 0;
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject, PyObjectPtr}, call = Ignored, retConversion = int.class, argConversions = {NativeToPythonNode.class, NativeToPythonNode.class, long.class})
    abstract static class GraalPyPrivate_Object_GetOptionalAttr extends CApiTernaryBuiltinNode {
        @Specialization
        static int getOptionalAttr(Object obj, Object attr, long resultPointer,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached PyObjectLookupAttrO lookupAttrNode,
                        @Cached EnsurePythonObjectNode ensureNode,
                        @Cached PythonToNativeInternalNode toNativeNode) {
            long result = NULLPTR;
            try {
                Object value = lookupAttrNode.execute(null, inliningTarget, obj, attr);
                if (value == PNone.NO_VALUE) {
                    return 0;
                }
                result = toNativeNode.executeNewRef(inliningTarget, ensureNode.execute(context, value, false));
                return 1;
            } finally {
                writePtr(resultPointer, result);
            }
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject, PyObjectPtr}, call = Ignored, retConversion = int.class, argConversions = {NativeToPythonNode.class, ToPythonStringNode.class,
                    long.class})
    abstract static class GraalPyPrivate_Object_GetMethod extends CApiTernaryBuiltinNode {
        @Specialization
        static int getMethod(Object receiver, TruffleString name, long resultPointer,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached PyObjectGetMethod getMethodNode,
                        @Cached EnsurePythonObjectNode ensureNode,
                        @Cached PythonToNativeInternalNode toNativeNode,
                        @Cached InlinedConditionProfile isBoundProfile) {
            long resultPointerValue = NULLPTR;
            try {
                Object result = getMethodNode.execute(null, inliningTarget, receiver, name);
                boolean isBound = isBoundProfile.profile(inliningTarget, result instanceof BoundDescriptor);
                if (isBound) {
                    result = ((BoundDescriptor) result).descriptor;
                }
                resultPointerValue = toNativeNode.executeNewRef(inliningTarget,
                                ensureNode.execute(context, result, false));
                return isBound ? 0 : 1;
            } finally {
                writePtr(resultPointer, resultPointerValue);
            }
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, ConstCharPtr, PyObjectPtr}, call = Ignored, retConversion = int.class, argConversions = {NativeToPythonNode.class, long.class, long.class})
    abstract static class GraalPyPrivate_Object_GetOptionalAttrString extends CApiTernaryBuiltinNode {
        @Specialization
        static int getOptionalAttr(Object obj, long attrPointer, long resultPointer,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached CApiTransitions.CharPtrToPythonStrictNode charPtrToString,
                        @Cached PyObjectLookupAttr lookupAttrNode,
                        @Cached EnsurePythonObjectNode ensureNode,
                        @Cached PythonToNativeInternalNode toNativeNode) {
            long result = NULLPTR;
            try {
                TruffleString string = (TruffleString) charPtrToString.execute(attrPointer);
                Object value = lookupAttrNode.execute(null, inliningTarget, obj, string);
                if (value == PNone.NO_VALUE) {
                    return 0;
                }
                result = toNativeNode.executeNewRef(inliningTarget, ensureNode.execute(context, value, false));
                return 1;
            } finally {
                writePtr(resultPointer, result);
            }
        }
    }

    /*
     * Moving this to pure-C regresses, because creating the TypeError through the C error API is
     * slower than upcalling and raising from Java.
     */
    @CApiBuiltin(ret = Py_hash_t, args = {PyObject}, call = Direct, retConversion = long.class, argConversions = {NativeToPythonNode.class})
    abstract static class PyObject_HashNotImplemented extends CApiUnaryBuiltinNode {
        @Specialization
        static long unhashable(Object obj,
                        @Bind Node inliningTarget) {
            throw PRaiseNode.raiseStatic(inliningTarget, PythonBuiltinClassType.TypeError, UNHASHABLE_TYPE_P, obj);
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject}, call = Ignored, retConversion = int.class, argConversions = {long.class})
    static int GraalPyPrivate_Object_IsTrue(long objPtr) {
        Object obj = NativeToPythonInternalNode.executeUncached(objPtr, false);
        return PyObjectIsTrueNode.executeUncached(obj) ? 1 : 0;
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject}, call = Direct, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class})
    abstract static class PyObject_Bytes extends CApiUnaryBuiltinNode {
        @Specialization(guards = "isBuiltinBytes(bytes)")
        static Object bytes(PBytes bytes) {
            return bytes;
        }

        @Specialization(guards = "isNoValue(obj)")
        static Object bytesNoValue(@SuppressWarnings("unused") Object obj,
                        @Bind PythonLanguage language) {
            /*
             * Note: CPython calls PyBytes_FromString("<NULL>") but we do not directly have it.
             * Therefore, we directly create the bytes object with string "<NULL>" here.
             */
            return PFactory.createBytes(language, BytesUtils.NULL_STRING);
        }

        @Fallback
        static Object doGeneric(Object obj,
                        @Bind Node inliningTarget,
                        @Cached GetClassNode getClassNode,
                        @Cached InlinedConditionProfile hasBytes,
                        @Cached("create(T___BYTES__)") LookupSpecialMethodNode lookupBytes,
                        @Cached CallUnaryMethodNode callBytes,
                        @Cached PyBytesCheckNode check,
                        @Cached BytesNodes.BytesFromObject fromObject,
                        @Cached PRaiseNode raiseNode) {
            Object bytesMethod = lookupBytes.execute(null, getClassNode.execute(inliningTarget, obj), obj);
            if (hasBytes.profile(inliningTarget, bytesMethod != PNone.NO_VALUE)) {
                Object bytes = callBytes.executeObject(null, bytesMethod, obj);
                if (check.execute(inliningTarget, bytes)) {
                    return bytes;
                } else {
                    throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.RETURNED_NONBYTES, T___BYTES__, bytes);
                }
            }
            byte[] bytes = fromObject.execute(null, obj);
            return PFactory.createBytes(PythonLanguage.get(inliningTarget), bytes);
        }
    }

    @CApiBuiltin(ret = PyObject, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {})
    abstract static class GraalPyPrivate_NotImplemented extends CApiNullaryBuiltinNode {
        @Specialization
        static Object run() {
            return PNotImplemented.NOT_IMPLEMENTED;
        }
    }

    @CApiBuiltin(ret = PyObject, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {})
    abstract static class GraalPyPrivate_NoValue extends CApiNullaryBuiltinNode {
        @Specialization
        static PNone doNoValue() {
            return PNone.NO_VALUE;
        }
    }

    @CApiBuiltin(ret = PyObject, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {})
    abstract static class GraalPyPrivate_None extends CApiNullaryBuiltinNode {
        @Specialization
        static PNone doNativeNone() {
            return PNone.NONE;
        }
    }

    @CApiBuiltin(ret = Void, args = {PyVarObject, Py_ssize_t}, call = Ignored, retConversion = void.class, argConversions = {NativeToPythonNode.class, long.class})
    abstract static class GraalPyPrivate_SET_SIZE extends CApiBinaryBuiltinNode {
        @Specialization
        static PNone set(PSequence obj, long size,
                        @Bind Node inliningTarget,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Cached InlinedBranchProfile basicProfile,
                        @Cached InlinedBranchProfile nativeProfile) {
            SequenceStorage storage = getSequenceStorageNode.execute(inliningTarget, obj);
            // Can't use SetLenNode as that decrefs items for native storages when shrinking
            if (storage instanceof ArrayBasedSequenceStorage basicStorage) {
                basicProfile.enter(inliningTarget);
                basicStorage.setNewLength((int) size);
            } else if (storage instanceof NativeSequenceStorage nativeStorage) {
                nativeProfile.enter(inliningTarget);
                nativeStorage.setNewLength((int) size);
            } else if (storage instanceof EmptySequenceStorage) {
                if (size > 0) {
                    throw CompilerDirectives.shouldNotReachHere("invalid Py_SET_SIZE call");
                }
            } else {
                throw CompilerDirectives.shouldNotReachHere("unhandled storage type");
            }
            return PNone.NO_VALUE;
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject}, call = Ignored, retConversion = int.class, argConversions = {long.class})
    abstract static class GraalPyPrivate_Object_IsFreed extends CApiUnaryBuiltinNode {
        @Specialization
        static int doLong(long pointer,
                        @Bind Node inliningTarget) {
            if (USE_PINNED_NATIVE_COMPANIONS) {
                return 0;
            }
            assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
            assert !HandlePointerConverter.pointsToPyIntHandle(pointer);
            assert !HandlePointerConverter.pointsToPyFloatHandle(pointer);
            int handleTableIndex = CStructAccess.readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
            Object reference = CApiTransitions.nativeStubLookupGet(PythonContext.get(inliningTarget).handleContext, pointer, handleTableIndex);
            Object referent;
            if (reference instanceof PythonObjectReference pythonObjectReference) {
                assert handleTableIndex == pythonObjectReference.getHandleTableIndex();
                referent = pythonObjectReference.get();
            } else {
                referent = reference;
            }
            return referent == null ? 1 : 0;
        }
    }

    @CApiBuiltin(ret = Void, args = {Pointer}, call = Ignored, retConversion = void.class, argConversions = {long.class})
    abstract static class GraalPyPrivate_Object_Dump extends CApiUnaryBuiltinNode {

        @Specialization
        @TruffleBoundary
        static int doGeneric(long pointer) {
            PythonContext context = PythonContext.get(null);
            PrintWriter stderr = new PrintWriter(context.getStandardErr());

            /*
             * At this point we don't know if the pointer is invalid, so we try to resolve it to an
             * object.
             */
            Object resolved = NativeToPythonInternalNode.executeUncached(pointer, false);

            // There are two cases we need to distinguish:
            // 1) The pointer object is a native pointer and is NOT a handle
            // 2) The pointer object is a native pointer and is a handle
            long refCnt;
            if (HandlePointerConverter.pointsToPyIntHandle(pointer) || HandlePointerConverter.pointsToPyFloatHandle(pointer)) {
                refCnt = IMMORTAL_REFCNT;
            } else {
                refCnt = CApiTransitions.readNativeRefCount(HandlePointerConverter.pointsToPyHandleSpace(pointer) ? HandlePointerConverter.pointerToStub(pointer) : pointer);
            }

            // first, write fields which are the least likely to crash
            stderr.println("ptrObject address  : 0x" + Long.toHexString(pointer));
            stderr.println("ptrObject refcount : " + refCnt);
            stderr.flush();

            Object type = GetClassNode.executeUncached(resolved);
            stderr.println("object type     : " + type);
            stderr.println("object type name: " + TypeNodes.GetNameNode.executeUncached(type));

            // the most dangerous part
            stderr.println("object repr     : ");
            stderr.flush();
            try {
                Object reprObj = PyObjectCallMethodObjArgs.executeUncached(context.getBuiltins(), BuiltinNames.T_REPR, resolved);
                stderr.println(CastToJavaStringNode.getUncached().execute(reprObj));
            } catch (PException | CannotCastException e) {
                // errors are ignored at this point
            }
            stderr.flush();
            return 0;
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject}, call = Direct, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class})
    abstract static class PyObject_ASCII extends CApiUnaryBuiltinNode {
        @Specialization(guards = "!isNoValue(obj)")
        static Object ascii(Object obj,
                        @Bind Node inliningTarget,
                        @Cached PyObjectAsciiAsObjectNode asciiNode) {
            return asciiNode.execute(null, inliningTarget, obj);
        }

        @Specialization(guards = "isNoValue(obj)")
        static TruffleString asciiNone(@SuppressWarnings("unused") PNone obj) {
            return StringLiterals.T_NULL_RESULT;
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject, PyObject}, call = Direct, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class,
                    NativeToPythonNode.class})
    abstract static class PyObject_Format extends CApiBinaryBuiltinNode {
        @Specialization
        static Object ascii(Object obj, Object spec,
                        @Cached PyObjectFormat format) {
            return format.execute(null, obj, spec);
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject}, call = Ignored, retConversion = long.class, argConversions = {long.class})
    static long GraalPyPrivate_Object_GetAIter(long objectPtr) {
        Object object = NativeToPythonInternalNode.executeUncached(objectPtr, false);
        Object result = PyObjectGetAIter.executeUncached(object);
        return PythonToNativeInternalNode.executeNewRefUncached(result);
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject}, call = Ignored, retConversion = long.class, argConversions = {long.class})
    static long GraalPyPrivate_Object_GetIter(long objectPtr) {
        Object object = NativeToPythonInternalNode.executeUncached(objectPtr, false);
        Object result = PyObjectGetIter.executeUncached(object);
        return PythonToNativeInternalNode.executeNewRefUncached(result);
    }

    /*
     * Moving this to pure C is much faster (100x) for true native tp_hash, but hashing managed
     * objects (e.g. Strings) regresses (also by ~100x).
     */
    @CApiBuiltin(ret = Py_hash_t, args = {PyObject}, call = Direct, retConversion = long.class, argConversions = {NativeToPythonNode.class})
    abstract static class PyObject_Hash extends CApiUnaryBuiltinNode {
        @Specialization
        static long hash(Object object,
                        @Bind Node inliningTarget,
                        @Cached PyObjectHashNode hashNode) {
            return hashNode.execute(null, inliningTarget, object);
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject}, call = Direct, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class})
    abstract static class PyObject_Dir extends CApiUnaryBuiltinNode {
        @Specialization
        static Object dir(Object object,
                        @Bind Node inliningTarget,
                        @Cached PyObjectDir dir) {
            return dir.execute(null, inliningTarget, object);
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {NativeToPythonNode.class})
    abstract static class GraalPyPrivate_Object_GenericGetDict extends CApiUnaryBuiltinNode {
        @Specialization
        static Object getDict(Object object,
                        @Bind Node inliningTarget,
                        @Cached GetOrCreateDictNode getDict) {
            return getDict.execute(inliningTarget, object);
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, PyObject}, call = Ignored, retConversion = int.class, argConversions = {NativeToPythonNode.class, NativeToPythonNode.class})
    abstract static class GraalPyPrivate_Is extends CApiBinaryBuiltinNode {
        @Specialization
        static int isTrue(Object a, Object b,
                        @Cached IsNode isNode) {
            return isNode.execute(a, b) ? 1 : 0;
        }
    }

    @CApiBuiltin(ret = PyObject, args = {PyObject, ConstCharPtr}, call = Ignored, retConversion = PythonToNativeNewRefNode.class, argConversions = {
                    NativeToPythonNode.class, CharPtrToPythonStrictNode.class})
    abstract static class GraalPyPrivate_Object_GetAttrString extends CApiBinaryBuiltinNode {
        @Specialization
        static Object doGeneric(Object v, TruffleString name,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetAttr getAttr) {
            return getAttr.execute(inliningTarget, v, name);
        }
    }

    @CApiBuiltin(ret = Int, args = {PyObject, ConstCharPtr, PyObject}, call = Ignored, retConversion = int.class, argConversions = {NativeToPythonNode.class,
                    CharPtrToPythonStrictNode.class, NativeToPythonNode.class})
    abstract static class GraalPyPrivate_Object_SetAttrString extends CApiTernaryBuiltinNode {
        @Specialization
        static int doGeneric(Object v, TruffleString name, Object w,
                        @Bind Node inliningTarget,
                        @Cached PyObjectSetAttr setAttr) {
            setAttr.execute(inliningTarget, v, name, w);
            return 0;
        }
    }
}
