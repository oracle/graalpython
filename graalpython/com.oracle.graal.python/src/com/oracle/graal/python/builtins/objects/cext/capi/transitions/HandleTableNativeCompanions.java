/*
 * Copyright (c) 2022, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.objects.cext.capi.transitions;

import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.pollReferenceQueueIfPending;

import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.nativeStubLookupPut;

import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.nativeStubLookupReserve;

import static com.oracle.graal.python.builtins.objects.cext.capi.CApiContext.USE_PINNED_NATIVE_COMPANIONS;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.nativeStubLookupGet;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.nativeStubLookupRemove;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.nativeStubLookupReplaceByWeak;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.GraalPyUnicodeObjectUtil.GRAALPY_UNICODE_INTERN_STATE_UNDETERMINED;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readIntField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writeDoubleField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writeIntField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writeLongField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writePtrField;
import static com.oracle.graal.python.builtins.objects.object.PythonObject.IMMORTAL_REFCNT;
import static com.oracle.graal.python.builtins.objects.object.PythonObject.MANAGED_REFCNT;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.NULLPTR;

import java.lang.ref.Reference;
import java.util.logging.Level;

import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.util.OverflowException;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.GCListRemoveNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.PyObjectGCDelNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.PyObjectGCTrackNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.HandleTableNativeCompanionsFactory.AllocateNativeObjectStubNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.CApiNativeStub;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandleContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonObjectReference;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.UpdateNativeCompanionOwnershipNode;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructs;
import com.oracle.graal.python.builtins.objects.floats.PFloat;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.str.StringNodes.StringMaterializeNode;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.builtins.objects.type.TypeFlags;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetTypeFlagsNode;
import com.oracle.graal.python.nodes.object.GetClassNode.GetPythonObjectClassNode;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.nativeaccess.NativeMemory;
import com.oracle.graal.python.runtime.sequence.storage.NativeSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

final class HandleTableNativeCompanions extends NativeCompanions {

    private static final TruffleLogger LOGGER = CApiContext.getLogger(CApiTransitions.class);

    HandleTableNativeCompanions() {
    }

    static void transitionReferenceOwnership(Node inliningTarget, PythonObjectReference pythonObjectReference, long taggedPointer, int handleTableIndex,
                    Ownership ownership, OwnershipTransition transition, boolean isLoggable,
                    PyObjectGCTrackNode gcTrackNode,
                    GCListRemoveNode gcListRemoveNode) {
        assert pythonObjectReference.handleTableIndex == handleTableIndex;
        assert pythonObjectReference.pointer == taggedPointer;
        if (ownership == Ownership.NATIVE_OWNED && !pythonObjectReference.isStrongReference()) {
            PythonObject pythonObject = pythonObjectReference.get();
            if (pythonObject == null) {
                CompilerDirectives.transferToInterpreterAndInvalidate();
                throw CompilerDirectives.shouldNotReachHere("reference was collected: 0x" + Long.toHexString(taggedPointer));
            }
            if (isLoggable) {
                logWeakToStrong(taggedPointer, handleTableIndex, pythonObject);
            }
            pythonObjectReference.retainManagedReferent(pythonObject);
            if (pythonObjectReference.gc) {
                gcTrackNode.executeOp(inliningTarget, taggedPointer);
            }
        } else if (ownership != Ownership.NATIVE_OWNED && pythonObjectReference.isStrongReference()) {
            if (isLoggable) {
                logStrongToWeak(taggedPointer, handleTableIndex, pythonObjectReference.get());
            }
            if (transition != OwnershipTransition.WEAKEN_FOR_GC && pythonObjectReference.gc) {
                gcListRemoveNode.executeOp(inliningTarget, taggedPointer);
            }
            pythonObjectReference.releaseManagedReferent();
        }
    }

    private static void makeDirectReferenceWeak(Node inliningTarget, HandleContext handleContext, PythonObject pythonObject, long taggedPointer, int handleTableIndex,
                    OwnershipTransition transition, boolean isLoggable,
                    GCListRemoveNode gcListRemoveNode,
                    InlinedConditionProfile isGcProfile,
                    GetPythonObjectClassNode getClassNode,
                    GetTypeFlagsNode getTypeFlagsNode,
                    StringMaterializeNode stringMaterializeNode) {
        assert !USE_PINNED_NATIVE_COMPANIONS;
        long untaggedPointer = HandlePointerConverter.pointerToStub(taggedPointer);

        if (isLoggable) {
            logStrongToWeak(taggedPointer, handleTableIndex, pythonObject);
        }

        Object type = getClassNode.execute(inliningTarget, pythonObject);
        boolean gc = (getTypeFlagsNode.execute(type) & TypeFlags.HAVE_GC) != 0;

        /*
         * At this point, we would commonly expect that 'pythonObject.getRefCount() ==
         * MANAGED_REFCNT'. However, in order to break reference cycles with managed objects, we
         * make references weak even if that is not the case. So, for all non-gc objects, we
         * strongly expect MANAGED_REFCNT.
         */
        assert gc || pythonObject.getRefCount() == MANAGED_REFCNT;

        PythonContext context = PythonContext.get(inliningTarget);
        if (transition == OwnershipTransition.RETURN_TO_MANAGED) {
            if (pythonObject instanceof PString stringObject && !stringObject.isMaterialized()) {
                /*
                 * The native companion is about to be released, so materialization must not
                 * keep a view of GraalPyUnicodeObject.data.
                 */
                stringMaterializeNode.execute(inliningTarget, stringObject, true);
            }
            // clear all links between the managed and the native companion object
            writeIntField(untaggedPointer, CFields.GraalPyObject__handle_table_index__i, 0);
            Object removed = CApiTransitions.nativeStubLookupRemove(handleContext, handleTableIndex);
            assert pythonObject == removed;
            pythonObject.clearNativePointer();
            NativeCompanions.get().free(context.getCApiContext(), taggedPointer, isGcProfile.profile(inliningTarget, gc));
        } else {
            /*
             * The reference should be weak but we may not release the native object stub. We
             * need to create a PythonObjectReference.
             */
            PythonObjectReference pythonObjectReference = PythonObjectReference.createStub(handleContext, pythonObject, false, taggedPointer, handleTableIndex, gc);
            nativeStubLookupReplaceByWeak(handleContext, handleTableIndex, pythonObjectReference, taggedPointer);

            /*
             * As soon as the reference is made weak, we remove it from the GC list because
             * there are ways to iterate a GC list (e.g. 'PyUnstable_GC_VisitObjects') and while
             * doing so, the objects may be accessed. Since weakly referenced objects may die
             * any time, this could lead to dangling pointers being used.
             */
            if (transition != OwnershipTransition.WEAKEN_FOR_GC && gc) {
                gcListRemoveNode.executeOp(inliningTarget, pythonObject.getNativePointer());
            }
        }
    }

    @TruffleBoundary
    private static void logStrongToWeak(long pointer, int handleTableIndex, PythonObject referent) {
        LOGGER.finer(String.format("reference 0x%x at index %d (object: %s): strong -> weak",
                        pointer, handleTableIndex, referent));
    }

    @TruffleBoundary
    private static void logWeakToStrong(long pointer, int handleTableIndex, PythonObject referent) {
        LOGGER.finer(String.format("reference 0x%x at index %d (object: %s): weak -> strong",
                        pointer, handleTableIndex, referent));
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class UpdateHandleTableNativeOwnershipNode extends Node {
        abstract void execute(Node inliningTarget, PythonObject pythonObject, Ownership ownership, OwnershipTransition transition);

        @Specialization
        static void doGeneric(Node inliningTarget, PythonObject pythonObject, Ownership ownership, OwnershipTransition transition,
                        @Cached InlinedBranchProfile hasWeakRef,
                        @Cached PyObjectGCTrackNode gcTrackNode,
                        @Cached GCListRemoveNode gcListRemoveNode,
                        @Cached InlinedConditionProfile isGcProfile,
                        @Cached GetPythonObjectClassNode getClassNode,
                        @Cached GetTypeFlagsNode getTypeFlagsNode,
                        @Cached StringMaterializeNode stringMaterializeNode) {
            assert CompilerDirectives.isPartialEvaluationConstant(transition);
            assert ownership != Ownership.IMMORTAL;
            assert pythonObject.getRefCount() != IMMORTAL_REFCNT;

            boolean isLoggable = LOGGER.isLoggable(Level.FINER);
            long taggedPointer = pythonObject.getNativePointer();

            /*
             * There are two cases: (1) the pythonObject has a PythonObjectReference, and (2)
             * doesn't have one. In case of (2), the object was strongly referenced so far and we
             * may now need to introduce a weak reference.
             */
            PythonObjectReference pythonObjectReference;
            if ((pythonObjectReference = pythonObject.ref) != null) {
                hasWeakRef.enter(inliningTarget);
                transitionReferenceOwnership(inliningTarget, pythonObjectReference, taggedPointer, pythonObjectReference.handleTableIndex,
                                ownership, transition, isLoggable,
                                gcTrackNode, gcListRemoveNode);
                Reference.reachabilityFence(pythonObject);
            } else if (ownership != Ownership.NATIVE_OWNED) {
                // 'pythonObject.ref == null' -> reference is strong

                assert !USE_PINNED_NATIVE_COMPANIONS;

                HandleContext handleContext = PythonContext.get(inliningTarget).handleContext;
                long untaggedPointer = HandlePointerConverter.pointerToStub(taggedPointer);
                int handleTableIndex = readIntField(untaggedPointer, CFields.GraalPyObject__handle_table_index__i);
                assert nativeStubLookupGet(handleContext, taggedPointer, handleTableIndex) == pythonObject;

                makeDirectReferenceWeak(inliningTarget, handleContext, pythonObject, taggedPointer, handleTableIndex,
                                transition, isLoggable,
                                gcListRemoveNode, isGcProfile, getClassNode, getTypeFlagsNode, stringMaterializeNode);
            }
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    abstract static class UpdateHandleTableNativeCompanionOwnershipNode extends UpdateNativeCompanionOwnershipNode {
        @Specialization
        static void doGeneric(HandleContext handleContext, long taggedPointer, Ownership ownership, OwnershipTransition transition,
                        @Bind Node inliningTarget,
                        @Cached InlinedBranchProfile hasWeakRef,
                        @Cached PyObjectGCTrackNode gcTrackNode,
                        @Cached GCListRemoveNode gcListRemoveNode,
                        @Cached InlinedConditionProfile isGcProfile,
                        @Cached GetPythonObjectClassNode getClassNode,
                        @Cached GetTypeFlagsNode getTypeFlagsNode) {
            assert CompilerDirectives.isPartialEvaluationConstant(transition);
            assert ownership != Ownership.IMMORTAL;

            assert transition != OwnershipTransition.RETURN_TO_MANAGED;
            int handleTableIndex = readIntField(HandlePointerConverter.pointerToStub(taggedPointer), CFields.GraalPyObject__handle_table_index__i);
            // A collected GC referent can leave a stub alive until its native references disappear.
            // pollReferenceQueue marks such a stub with index zero; refcount notifications are no-ops.
            if (handleTableIndex == 0 && transition != OwnershipTransition.WEAKEN_FOR_GC) {
                return;
            }
            boolean isLoggable = LOGGER.isLoggable(Level.FINER);

            /*
             * There are two cases: (1) the pythonObject has a PythonObjectReference, and (2)
             * doesn't have one. In case of (2), the object was strongly referenced so far and we
             * may now need to introduce a weak reference.
             */
            assert HandlePointerConverter.pointsToPyHandleSpace(taggedPointer);
            assert !HandlePointerConverter.pointsToPyIntHandle(taggedPointer);
            assert !HandlePointerConverter.pointsToPyFloatHandle(taggedPointer);

            CApiNativeStub ref = nativeStubLookupGet(handleContext, taggedPointer, handleTableIndex);
            if (ref instanceof PythonObjectReference pythonObjectReference) {
                hasWeakRef.enter(inliningTarget);
                transitionReferenceOwnership(inliningTarget, pythonObjectReference, taggedPointer, handleTableIndex,
                                ownership, transition, isLoggable,
                                gcTrackNode, gcListRemoveNode);
            } else if (ownership != Ownership.NATIVE_OWNED) {
                // no PythonObjectReference in the handle table -> reference is strong

                /*
                 * At this point, it must be a PythonObject because all PythonAbstractObjects that
                 * are not PythonObject (e.g. PEllipsis and such) are immortal and cannot be made
                 * weak.
                 */
                assert ref instanceof PythonObject;
                PythonObject pythonObject = (PythonObject) ref;
                assert pythonObject.ref == null;

                // Pointer notifications cannot reclaim a live companion, so no materialization is needed.
                makeDirectReferenceWeak(inliningTarget, handleContext, pythonObject, taggedPointer, handleTableIndex,
                                transition, isLoggable,
                                gcListRemoveNode, isGcProfile, getClassNode, getTypeFlagsNode, null);
            }
        }
    }

    @Override
    void free(CApiContext cApiContext, long pointer, boolean gc) {
        assertCompanionPointer(pointer);
        assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
        assert !HandlePointerConverter.pointsToPyIntHandle(pointer);
        assert !HandlePointerConverter.pointsToPyFloatHandle(pointer);
        boolean isLoggable = LOGGER.isLoggable(Level.FINE);
        long rawPointer = HandlePointerConverter.pointerToStub(pointer);
        if (GraalPyUnicodeObjectUtil.isGraalPyUnicodeObject(rawPointer)) {
            if (!GraalPyUnicodeObjectUtil.isCompact(rawPointer)) {
                if (isLoggable) {
                    LOGGER.fine(PythonUtils.formatJString("releasing native non-compact GraalPyUnicodeObject stub 0x%x", rawPointer));
                }
                long nonCompactDataPointer = GraalPyUnicodeObjectUtil.getNonCompactDataPointer(rawPointer);
                /*
                 * If 'rawPointer + sizeof(GraalPyUnicodeObject) == nonCompactDataPointer', this indicates that the compact flag is incorrect. However, this is
                 * not guaranteed because the allocated memory of the GraalPyUnicodeObject and the data could, by accident, be consecutive. So, we cannot assert this.
                 */
                if (isLoggable && rawPointer + CStructs.GraalPyUnicodeObject.size() == nonCompactDataPointer) {
                    LOGGER.fine(PythonUtils.formatJString("Non-compact data pointer looks like compact data (GraalPyUnicodeObject=0x%x, data=0x%x)", rawPointer, nonCompactDataPointer));
                }
                NativeMemory.free(nonCompactDataPointer);
            }
            long utf8data = GraalPyUnicodeObjectUtil.getUtf8DataPointer(rawPointer);
            if (utf8data != NULLPTR) {
                if (isLoggable) {
                    LOGGER.fine(PythonUtils.formatJString("releasing native utf8 data of GraalPyUnicodeObject stub 0x%x", utf8data));
                }
                NativeMemory.free(utf8data);
            }
        }
        if (gc) {
            PyObjectGCDelNode.executeUncached(pointer);
        } else {
            if (isLoggable) {
                LOGGER.fine(PythonUtils.formatJString("releasing native object stub 0x%x", rawPointer));
            }
            NativeMemory.free(rawPointer);
        }
    }

    @Override
    void releaseAll(PythonContext context) {
        HandleContext handleContext = context.handleContext;

        for (int i = HandleContext.FIRST_VALID_INDEX; i < handleContext.nativeStubLookup.length; i++) {
            CApiNativeStub ref = handleContext.nativeStubLookup[i];
            // not all slots of the handle table are currently used
            if (ref == null) {
                continue;
            }

            assert ref instanceof PythonObject || ref instanceof PythonObjectReference || CApiContext.isSpecialSingleton(ref);

            nativeStubLookupRemove(handleContext, i);
            if (ref instanceof PythonObjectReference pythonObjectReference) {
                free(context.getCApiContext(), pythonObjectReference.pointer, pythonObjectReference.gc);
            } else if (ref instanceof PythonObject pythonObject) {
                long pointer = pythonObject.getNativePointer();
                pythonObject.clearNativePointer();
                Object type = GetClassNode.executeUncached(pythonObject);
                boolean isGc = (GetTypeFlagsNode.executeUncached(type) & TypeFlags.HAVE_GC) != 0;
                // all pointers in 'nativeStubLookup' need to be tagged pointers
                assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
                free(context.getCApiContext(), pointer, isGc);
            }
            // The remaining type of objects are special singletons which are free'd separately.
        }
    }

    @Override
    void release(CApiContext context, long pointer) {
        assertCompanionPointer(pointer);
        int index = readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
        nativeStubLookupRemove(context.getContext().handleContext, index);
        assert index <= 0 || nativeStubLookupGet(context.getContext().handleContext, pointer, index) == null;
        free(context, pointer, false);
    }

    @GenerateUncached
    @GenerateInline(false)
    abstract static class CreateHandleTableNativeCompanionNode extends CreateNativeCompanionNode {

        @Specialization
        static long doGeneric(PythonObject pythonObject, long initialRefCount,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile isVarObjectProfile,
                        @Cached InlinedConditionProfile isGcProfile,
                        @Cached InlinedConditionProfile isFloatObjectProfile,
                        @Cached InlinedConditionProfile isStringObjectProfile,
                        @Cached GetPythonObjectClassNode getClassNode,
                        @Cached GetTypeFlagsNode getTypeFlagsNode,
                        @Cached TruffleString.CodePointLengthNode codePointLengthNode,
                        @Cached AllocateNativeObjectStubNode allocateNativeObjectStubNode) {
            assert !(pythonObject instanceof PythonManagedClass);
            assert !CApiContext.isSpecialSingleton(pythonObject);
            Object type = getClassNode.execute(inliningTarget, pythonObject);
            boolean gc = isGcProfile.profile(inliningTarget, (getTypeFlagsNode.execute(type) & TypeFlags.HAVE_GC) != 0);
            CStructs ctype;
            if (isVarObjectProfile.profile(inliningTarget, pythonObject instanceof PTuple)) {
                ctype = CStructs.GraalPyVarObject;
            } else if (isFloatObjectProfile.profile(inliningTarget, pythonObject instanceof PFloat)) {
                ctype = CStructs.GraalPyFloatObject;
            } else if (isStringObjectProfile.profile(inliningTarget, pythonObject instanceof PString)) {
                ctype = CStructs.GraalPyUnicodeObject;
                if (!((PString) pythonObject).isMaterialized()) {
                    throw CompilerDirectives.shouldNotReachHere("unmaterialized PString should already have a native unicode stub");
                }
            } else {
                ctype = CStructs.GraalPyObject;
            }

            long taggedPointer = allocateNativeObjectStubNode.execute(inliningTarget, pythonObject, type, ctype, initialRefCount, gc, 0);

            // allocate a native stub object (C type: GraalPy*Object)
            if (ctype == CStructs.GraalPyVarObject) {
                assert pythonObject instanceof PTuple;
                SequenceStorage sequenceStorage = ((PTuple) pythonObject).getSequenceStorage();
                long realPointer = HandlePointerConverter.pointerToStub(taggedPointer);
                writeLongField(realPointer, CFields.GraalPyVarObject__ob_size, sequenceStorage.length());
                long obItemPtr = NULLPTR;
                if (sequenceStorage instanceof NativeSequenceStorage nativeSequenceStorage) {
                    obItemPtr = nativeSequenceStorage.getPtr();
                }
                writePtrField(realPointer, CFields.GraalPyVarObject__ob_item, obItemPtr);
            } else if (ctype == CStructs.GraalPyFloatObject) {
                assert pythonObject instanceof PFloat;
                long realPointer = HandlePointerConverter.pointerToStub(taggedPointer);
                writeDoubleField(realPointer, CFields.GraalPyFloatObject__ob_fval, ((PFloat) pythonObject).getValue());
            } else if (ctype == CStructs.GraalPyUnicodeObject) {
                assert pythonObject instanceof PString;
                long realPointer = HandlePointerConverter.pointerToStub(taggedPointer);
                PString string = (PString) pythonObject;
                writeLongField(realPointer, CFields.GraalPyUnicodeObject__length, codePointLengthNode.execute(string.getMaterialized(), PythonUtils.TS_ENCODING));
                // AllocateNativeObjectStubNode zeroes the whole allocated struct. We therefore expect the state field to be uninitialized.
                assert !GraalPyUnicodeObjectUtil.isStateInitialized(realPointer);
            }

            return taggedPointer;
        }
    }

    @Override
    long allocateSingleton(Node inliningTarget, PythonAbstractObject object, Object type, long initialRefCount) {
        return AllocateNativeObjectStubNode.executeUncached(object, type, CStructs.GraalPyObject, initialRefCount, false, 0);
    }

    @Override
    public long allocateUnicode(PString string, long initialRefCount, long length, long byteLength, int charSize, boolean ascii, long allocationSize) {
        long pointer = AllocateNativeObjectStubNode.executeUncached(string, PythonBuiltinClassType.PString, CStructs.GraalPyUnicodeObject, initialRefCount, false, allocationSize);
        string.setNativePointer(pointer);
        long rawPointer = HandlePointerConverter.pointerToStub(pointer);
        long data = rawPointer + CStructs.GraalPyUnicodeObject.size();
        GraalPyUnicodeObjectUtil.initializeGraalPyUnicodeObject(rawPointer, data, length, byteLength, charSize, ascii, GRAALPY_UNICODE_INTERN_STATE_UNDETERMINED, true);
        return pointer;
    }

    @Override
    public long allocateUnicodeData(PString string, long size) {
        return NativeMemory.malloc(size);
    }

    @Override
    public long allocateUnicodeUtf8(PString string, long size) {
        return NativeMemory.malloc(size);
    }

    @Override
    PythonAbstractObject load(PythonContext context, long pointer, boolean allowMissing) {
        CApiNativeStub reference = lookup(context, pointer);
        if (reference instanceof PythonAbstractObject object) {
            return object;
        } else if (reference instanceof PythonObjectReference weak) {
            return weak.get();
        }
        assert reference == null;
        if (!allowMissing) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            throw CompilerDirectives.shouldNotReachHere("reference was freed: " + Long.toHexString(pointer));
        }
        return null;
    }

    @Override
    PythonAbstractObject loadForTransition(PythonContext context, long pointer) {
        CApiNativeStub reference = lookup(context, pointer);
        if (reference instanceof PythonAbstractObject object) {
            return object;
        } else if (reference instanceof PythonObjectReference weak) {
            return weak.get();
        }
        assert reference == null;
        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(PythonUtils.formatJString("managed weak reference has been collected: 0x%x", pointer));
        }
        return PNone.NO_VALUE;
    }

    private static CApiNativeStub lookup(PythonContext context, long pointer) {
        int index = readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
        return nativeStubLookupGet(context.handleContext, pointer, index);
    }

    /**
     * Allocates the common off-heap stub and registers its handle. Shared by ordinary object
     * allocation, immortal singletons, and Unicode allocations with trailing character data.
     * Callers initialize the object-specific fields after this node returns.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class AllocateNativeObjectStubNode extends Node {

        @TruffleBoundary
        public static long executeUncached(PythonAbstractObject object, Object type, CStructs ctype, long initialRefCount, boolean gc, long extraSize) {
            return AllocateNativeObjectStubNodeGen.getUncached().execute(null, object, type, ctype, initialRefCount, gc, extraSize);
        }

        public abstract long execute(Node inliningTarget, PythonAbstractObject object, Object type, CStructs ctype, long initialRefCount, boolean gc, long extraSize);

        @Specialization
        static long doGeneric(Node inliningTarget, PythonAbstractObject object, Object type, CStructs ctype, long initialRefCount, boolean gc, long extraSize,
                        @Cached(inline = false) GilNode gil,
                        @Cached(inline = false) CStructAccess.WriteObjectNewRefNode writeObjectNode,
                        @Cached PyObjectGCTrackNode gcTrackNode) {
            CApiTransitions.log(object);
            // Pinned companions use their own allocator.
            if (USE_PINNED_NATIVE_COMPANIONS) {
                throw CompilerDirectives.shouldNotReachHere();
            }

            PythonContext pythonContext = PythonContext.get(inliningTarget);
            pollReferenceQueueIfPending(pythonContext);

            /*
             * Allocate a native stub object (C type: GraalPy*Object). For types that participate in
             * Python's GC, we will also allocate space for 'PyGC_Head'.
             */
            long presize = gc ? CStructs.PyGC_Head.size() : 0;
            long allocationSize = ctype.size() + presize + extraSize;
            long stubPointer = NativeMemory.malloc(allocationSize);
            NativeMemory.memset(stubPointer, (byte) 0, ctype.size() + presize);

            HandleContext handleContext = pythonContext.handleContext;
            long taggedPointer = HandlePointerConverter.stubToPointer(stubPointer);

            long taggedGCHead = 0;
            if (gc) {
                // adjust allocation count of generation
                // GCState *gcstate = get_gc_state();
                long gcState = pythonContext.getCApiContext().getGCState();
                assert gcState != 0L;
                // compute start address of embedded array; essentially '&gcstate->generations[0]'
                long generations = CStructAccess.getFieldPtr(gcState, CFields.GCState__generations);

                // gcstate->generations[0].count++;
                int count = CStructAccess.readIntField(generations, CFields.GCGeneration__count);
                CStructAccess.writeIntField(generations, CFields.GCGeneration__count, count + 1);

                /*
                 * The corresponding location in CPython (i.e. 'typeobject.c: PyType_GenericAlloc')
                 * would now track the object. We don't do that yet because the object is still
                 * weakly referenced. As soon as someone increfs, the object will be added to the
                 * young generation.
                 */

                // same as in 'gcmodule.c: gc_alloc': PyObject *op = (PyObject *)(mem + presize);
                taggedGCHead = taggedPointer;
                stubPointer += presize;
                taggedPointer += presize;
            }

            CStructAccess.writeLongField(stubPointer, CFields.PyObject__ob_refcnt, initialRefCount);

            // TODO(fa): this should not require the GIL (GR-51314)
            boolean acquired = gil.acquire();
            try {
                writeObjectNode.write(stubPointer, CFields.PyObject__ob_type, type);
                int idx = nativeStubLookupReserve(handleContext);
                // We don't allow 'handleTableIndex == 0' to avoid that zeroed memory
                // accidentally maps to some valid object.
                assert idx > 0;
                CStructAccess.writeIntField(stubPointer, CFields.GraalPyObject__handle_table_index__i, idx);
                CApiNativeStub ref;
                if (Ownership.fromRefCount(initialRefCount).requiresNativeRoot()) {
                    ref = object;

                    assert !gc || taggedGCHead != 0;
                    if (gc) {
                        /*
                         * Note: The following part will require the GIL even if we resolve GR-51314
                         * and remove the outer acquire.
                         */
                        assert pythonContext.ownsGil();
                        gcTrackNode.executeGc(inliningTarget, taggedGCHead);
                    }
                } else {
                    /*
                     * If the object is not a 'PythonObject', it is expected to be immortal and will
                     * not reach this branch. This is, e.g., the case for singletons like PNone.
                     */
                    assert !CApiContext.isSpecialSingleton(object);
                    ref = PythonObjectReference.createStub(handleContext, (PythonObject) object, false, taggedPointer, idx, gc);
                }
                nativeStubLookupPut(handleContext, idx, ref, taggedPointer);
            } catch (OverflowException e) {
                /*
                 * The OverflowException may be thrown by 'nativeStubLookupReserve' and indicates
                 * that we cannot resize the handle table anymore. This essentially indicates a
                 * Python-level MemoryError.
                 */
                CompilerDirectives.transferToInterpreterAndInvalidate();
                throw PRaiseNode.raiseStatic(inliningTarget, PythonBuiltinClassType.MemoryError);
            } finally {
                gil.release(acquired);
            }
            return CApiTransitions.logResult(taggedPointer);
        }
    }

}
