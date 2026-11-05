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

import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonObjectReference;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.UpdateStrongRefNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.UpdateNativeCompanionReferenceNode;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;

import static com.oracle.graal.python.builtins.objects.cext.capi.CApiContext.USE_PINNED_NATIVE_COMPANIONS;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.GraalPyUnicodeObjectUtil.GRAALPY_UNICODE_INTERN_STATE_UNDETERMINED;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readIntField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writeIntField;
import static com.oracle.graal.python.builtins.objects.object.PythonObject.MANAGED_REFCNT;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.NULLPTR;

import java.lang.ref.Reference;
import java.util.logging.Level;

import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.GCListRemoveNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.PyObjectGCTrackNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CExtNodes.EnsurePythonObjectNode;
import com.oracle.graal.python.builtins.objects.cext.capi.PinnedGraalPyObject;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandleContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeNewRefNode;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.floats.PFloat;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.builtins.objects.type.TypeFlags;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetTypeFlagsNode;
import com.oracle.graal.python.nodes.object.GetClassNode.GetPythonObjectClassNode;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.sequence.storage.NativeSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

final class PinnedNativeCompanions extends NativeCompanions {

    private static final TruffleLogger LOGGER = CApiContext.getLogger(CApiTransitions.class);

    PinnedNativeCompanions() {
    }

    static void keepAliveListPut(HandleContext context, PinnedGraalPyObject value) {
        assert USE_PINNED_NATIVE_COMPANIONS : "keep alive list requires pinned native companions";
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Putting pinned native companion 0x%x into keep-alive list",
                            value.pinnedGraalPyObjectToTaggedPointer(PythonContext.get(null).getCApiContext())));
        }
        assert context.keepAliveListHead != null;
        PinnedGraalPyObject tail = context.keepAliveListHead.prev;
        assert tail.next == context.keepAliveListHead;
        value.next = tail.next;
        tail.next = value;
        value.prev = tail;
        context.keepAliveListHead.prev = value;
    }

    static void keepAliveListRemove(HandleContext context, PinnedGraalPyObject value) {
        assert USE_PINNED_NATIVE_COMPANIONS : "keep alive list requires pinned native companions";
        assert PInt.isIntRange(value.handleTableIndex);

        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Removing pinned native companion 0x%x from keep-alive list",
                            value.pinnedGraalPyObjectToTaggedPointer(PythonContext.get(null).getCApiContext())));
        }

        value.prev.next = value.next;
        value.next.prev = value.prev;
        value.prev = null;
        value.next = null;

        /*
         * If we remove the companion from the keep-alive list, it is no longer under our control
         * when it will be collected. It may therefore not be part of any Python GC list.
         */
        assert value.gcNext == 0;
    }

    @Override
    void free(CApiContext context, long pointer, boolean gc) {
        assertCompanionPointer(pointer);
        assert !gc;
        PinnedGraalPyObject companion = PinnedGraalPyObject.fromTaggedPointer(context, pointer);
        assert companion.isStrongReference();
        keepAliveListRemove(context.getContext().handleContext, companion);
        companion.managedObject = null;
    }

    @Override
    void releaseAll(PythonContext context) {
        HandleContext handleContext = context.handleContext;
        PinnedGraalPyObject head = handleContext.keepAliveListHead;
        while (head.next != head) {
            PinnedGraalPyObject nativeCompanion = head.next;
            // Unlink the native GC entry before releasing the Java root. The referent may
            // already be weak or collected, so derive the pointer from the companion itself.
            if (nativeCompanion.gcNext != 0) {
                GCListRemoveNode.executeOpUncached(nativeCompanion.pinnedGraalPyObjectToTaggedPointer(context.getCApiContext()));
            }
            keepAliveListRemove(handleContext, nativeCompanion);
            nativeCompanion.managedObject = null;
        }

    }

    @Override
    void release(CApiContext context, long pointer) {
        assertCompanionPointer(pointer);
        PinnedGraalPyObject companion = PinnedGraalPyObject.fromTaggedPointer(context, pointer);
        if (companion.isStrongReference()) {
            assert companion.managedObject != null;
            free(context, pointer, false);
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    abstract static class CreatePinnedNativeCompanionNode extends CreateNativeCompanionNode {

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
                        @Cached PythonToNativeNewRefNode toNative,
                        @Cached PyObjectGCTrackNode gcTrackNode) {
            assert !(pythonObject instanceof PythonManagedClass);
            assert !CApiContext.isSpecialSingleton(pythonObject);
            Object type = getClassNode.execute(inliningTarget, pythonObject);
            boolean gc = isGcProfile.profile(inliningTarget, (getTypeFlagsNode.execute(type) & TypeFlags.HAVE_GC) != 0);
            PythonContext pythonContext = PythonContext.get(inliningTarget);
            long obType = toNative.execute(type);
            PinnedGraalPyObject graalPyVarObject;
            if (isVarObjectProfile.profile(inliningTarget, pythonObject instanceof PTuple)) {
                SequenceStorage sequenceStorage = ((PTuple) pythonObject).getSequenceStorage();
                long obItemPtr = NULLPTR;
                if (sequenceStorage instanceof NativeSequenceStorage nativeSequenceStorage) {
                    obItemPtr = nativeSequenceStorage.getPtr();
                }
                graalPyVarObject = PinnedGraalPyObject.createPyVarObject(initialRefCount, obType, sequenceStorage.length(), obItemPtr);
            } else if (isFloatObjectProfile.profile(inliningTarget, pythonObject instanceof PFloat)) {
                double fval = ((PFloat) pythonObject).getValue();
                graalPyVarObject = PinnedGraalPyObject.createPyFloatObject(initialRefCount, obType, fval);
            } else if (isStringObjectProfile.profile(inliningTarget, pythonObject instanceof PString)) {
                PString stringObject = (PString) pythonObject;
                if (!stringObject.isMaterialized()) {
                    throw CompilerDirectives.shouldNotReachHere("unmaterialized PString should already have a native unicode stub");
                }
                graalPyVarObject = PinnedGraalPyObject.createPyUnicodeObject(initialRefCount, obType, codePointLengthNode.execute(stringObject.getMaterialized(), PythonUtils.TS_ENCODING));
            } else {
                graalPyVarObject = PinnedGraalPyObject.createPyObject(initialRefCount, obType);
            }
            CApiContext cApiContext = pythonContext.getCApiContext();
            long pointer = attach(pythonContext, pythonObject, graalPyVarObject, initialRefCount);
            if (initialRefCount > MANAGED_REFCNT) {
                if (gc) {
                    // adjust allocation count of generation
                    // GCState *gcstate = get_gc_state();
                    long gcState = cApiContext.getGCState();
                    assert gcState != NULLPTR;
                    // compute start address of embedded array; essentially
                    // '&gcstate->generations[0]'
                    long generations = CStructAccess.getFieldPtr(gcState, CFields.GCState__generations);

                    // gcstate->generations[0].count++;
                    int count = readIntField(generations, CFields.GCGeneration__count);
                    writeIntField(generations, CFields.GCGeneration__count, count + 1);

                    // Now, track the new object (see 'typeobject.c: PyType_GenericAlloc')

                    /*
                     * Note: The following part will require the GIL even if we resolve GR-51314
                     * and remove the outer acquire.
                     */
                    assert pythonContext.ownsGil();
                    gcTrackNode.executeOp(inliningTarget, pointer);
                }
            }
            Reference.reachabilityFence(graalPyVarObject);
            return pointer;
        }
    }

    private static long attach(PythonContext context, PythonAbstractObject object, PinnedGraalPyObject companion, long initialRefCount) {
        if (object instanceof PythonObject pythonObject) {
            companion.setManagedObject(pythonObject);
        } else {
            companion.setSpecialSingleton(object);
        }
        long pointer = companion.pinnedGraalPyObjectToTaggedPointer(context.getCApiContext());
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Creating pinned native companion 0x%x for object %s", pointer, object));
        }
        // Pinning stabilizes the address but does not keep an object alive. Native ownership must
        // establish a Java root before the pointer is handed to C code.
        if (initialRefCount > MANAGED_REFCNT) {
            keepAliveListPut(context.handleContext, companion);
            assert companion.isStrongReference();
        }
        return pointer;
    }

    @Override
    long allocateSingleton(Node inliningTarget, PythonAbstractObject object, Object type, long initialRefCount) {
        PythonContext context = PythonContext.get(inliningTarget);
        long obType = PythonToNativeInternalNode.executeUncached(EnsurePythonObjectNode.executeUncached(context, type), true);
        return attach(context, object, PinnedGraalPyObject.createPyObject(initialRefCount, obType), initialRefCount);
    }

    @Override
    public long allocateUnicode(PString string, long initialRefCount, long length, long byteLength, int charSize, boolean ascii, long allocationSize) {
        PythonContext context = PythonContext.get(null);
        long obType = PythonToNativeInternalNode.executeUncached(context.lookupType(PythonBuiltinClassType.PString), true);
        // Handle-space Unicode objects use the data field even for logically compact storage.
        long state = GraalPyUnicodeObjectUtil.createState(charSize, ascii, GRAALPY_UNICODE_INTERN_STATE_UNDETERMINED, true);
        PinnedGraalPyObject companion = PinnedGraalPyObject.createPyUnicodeObjectWithData(initialRefCount, obType, length, state, allocationSize);
        long pointer = attach(context, string, companion, initialRefCount);
        string.setNativePointer(pointer);
        return pointer;
    }

    @Override
    public long allocateUnicodeData(PString string, long size) {
        assert string.nativeCompanion != null;
        return string.nativeCompanion.allocateUnicodeData(size);
    }

    @Override
    public long allocateUnicodeUtf8(PString string, long size) {
        assert string.nativeCompanion != null;
        return string.nativeCompanion.allocateUnicodeUtf8(size);
    }

    @Override
    PythonAbstractObject load(PythonContext context, long pointer, boolean allowMissing) {
        return PinnedGraalPyObject.loadManagedObject(context.getCApiContext(), pointer);
    }

    @Override
    boolean verifyReference(PythonObject object, long pointer) {
        if (!HandlePointerConverter.pointsToPyHandleSpace(pointer)) {
            return true;
        }
        return object.nativeCompanion != null &&
                        (object.getRefCount() <= MANAGED_REFCNT || object.nativeCompanion.isStrongReference());
    }

    @Override
    public boolean verifyRefcount(long pointer, long expectedRefcount) {
        return PinnedGraalPyObject.verifyRefcount(pointer, expectedRefcount);
    }

    @Override
    public boolean isFreed(PythonContext context, long pointer) {
        // Pinned companions leave native GC lists before their Java roots are dropped.
        return false;
    }

    @GenerateUncached
    @GenerateInline(false)
    abstract static class UpdatePinnedStrongRefNode extends UpdateStrongRefNode {
        @Specialization
        static void doGeneric(PythonObject pythonObject, boolean setStrong, boolean release, boolean keepInGcList,
                        @Bind Node inliningTarget,
                        @Cached InlinedBranchProfile hasWeakRef,
                        @Cached PyObjectGCTrackNode gcTrackNode,
                        @Cached GCListRemoveNode gcListRemoveNode,
                        @Cached UpdateNativeCompanionReferenceNode updateCompanionNode) {
            assert CompilerDirectives.isPartialEvaluationConstant(release);
            assert CompilerDirectives.isPartialEvaluationConstant(keepInGcList);
            assert pythonObject.getRefCount() != PythonObject.IMMORTAL_REFCNT;
            long pointer = pythonObject.getNativePointer();
            if (HandlePointerConverter.pointsToPyHandleSpace(pointer)) {
                assert pythonObject.nativeCompanion != null;
                updateCompanionNode.execute(PythonContext.get(inliningTarget).handleContext, pointer, setStrong, keepInGcList);
                // Keep the object and its companion alive while the child operates on the pointer.
                Reference.reachabilityFence(pythonObject);
            } else {
                // Full off-heap replacement structs share PythonObjectReference on both backends.
                PythonObjectReference reference = pythonObject.ref;
                assert reference != null;
                hasWeakRef.enter(inliningTarget);
                HandleTableNativeCompanions.handlePythonObjectReference(inliningTarget, reference, pointer, reference.handleTableIndex,
                                setStrong, keepInGcList, LOGGER.isLoggable(Level.FINER), gcTrackNode, gcListRemoveNode);
                Reference.reachabilityFence(pythonObject);
            }
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    abstract static class UpdatePinnedNativeCompanionReferenceNode extends UpdateNativeCompanionReferenceNode {
        @Specialization
        static void doGeneric(HandleContext handleContext, long taggedPointer, boolean setStrong, boolean keepInGcList,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGCTrackNode gcTrackNode,
                        @Cached GCListRemoveNode gcListRemoveNode,
                        @Cached GetPythonObjectClassNode getClassNode,
                        @Cached GetTypeFlagsNode getTypeFlagsNode) {
            assertCompanionPointer(taggedPointer);
            assert CompilerDirectives.isPartialEvaluationConstant(keepInGcList);
            PythonContext context = PythonContext.get(inliningTarget);
            PinnedGraalPyObject nativeCompanion = PinnedGraalPyObject.fromTaggedPointer(context.getCApiContext(), taggedPointer);
            boolean isLoggable = LOGGER.isLoggable(Level.FINER);
            assert USE_PINNED_NATIVE_COMPANIONS;
            assert nativeCompanion.pinnedGraalPyObjectToTaggedPointer(context.getCApiContext()) == taggedPointer;

            boolean isStrong = nativeCompanion.isStrongReference();
            boolean needsUnroot = false;
            if (setStrong && !isStrong) {
                if (nativeCompanion.next == null) {
                    keepAliveListPut(context.handleContext, nativeCompanion);
                }
                nativeCompanion.makeStrongReferent();
                assert nativeCompanion.isStrongReference();
                if (isLoggable) {
                    LOGGER.finer(PythonUtils.formatJString("Change reference 0x%x to object %s from weak to strong", taggedPointer, nativeCompanion.managedObject));
                }
                if (nativeCompanion.managedObject instanceof PythonObject pythonObject) {
                    Object type = getClassNode.execute(inliningTarget, pythonObject);
                    if ((getTypeFlagsNode.execute(type) & TypeFlags.HAVE_GC) != 0) {
                        gcTrackNode.executeOp(inliningTarget, taggedPointer);
                    }
                }
            } else if (!setStrong && isStrong) {
                if (isLoggable) {
                    LOGGER.finer(PythonUtils.formatJString("Change reference 0x%x to object %s from strong to weak", taggedPointer, nativeCompanion.managedObject));
                }
                /*
                 * Since we have no "finalizers" that will run as soon as the object dies, we need
                 * to remove the native companion from any GC list here because it is now no longer
                 * under our control when it will be collected.
                 */
                if (keepInGcList) {
                    nativeCompanion.makeWeakReferent();
                    needsUnroot = nativeCompanion.obRefcnt == MANAGED_REFCNT;
                } else {
                    if (nativeCompanion.gcNext != 0) {
                        assert (GetTypeFlagsNode.executeUncached(GetClassNode.executeUncached(nativeCompanion.managedObject)) & TypeFlags.HAVE_GC) != 0;
                        gcListRemoveNode.executeOp(inliningTarget, taggedPointer);
                    }
                    needsUnroot = true;
                }
            } else if (!setStrong && !keepInGcList && nativeCompanion.next != null) {
                /*
                 * A GC cycle may have made the referent weak while native references still kept
                 * the companion alive. Once those references are released, the refcount reaches
                 * MANAGED_REFCNT and we can safely unlink the already untracked companion.
                 */
                assert nativeCompanion.gcNext == 0;
                assert nativeCompanion.obRefcnt == MANAGED_REFCNT;
                needsUnroot = true;
            }

            if (needsUnroot) {
                keepAliveListRemove(context.handleContext, nativeCompanion);
            }
            assert setStrong || !nativeCompanion.isStrongReference();
        }
    }

}
