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

import static com.oracle.graal.python.builtins.objects.cext.capi.CApiContext.USE_PINNED_NATIVE_COMPANIONS;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.pollReferenceQueueIfPending;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.subNativeRefCount;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.logging.Level;

import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiLoggers;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.GCListRemoveNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.PyObjectGCDelNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.PyObjectGCTrackNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.CApiNativeStub;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandleContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonObjectReference;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.UpdateNativeCompanionOwnershipNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.HandleTableNativeCompanionsFactory.AllocateNativeObjectStubNodeGen;
import com.oracle.graal.python.builtins.objects.cext.common.HandleStack;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructs;
import com.oracle.graal.python.builtins.objects.floats.PFloat;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.str.StringNodes.StringMaterializeNode;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeFlags;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetTypeFlagsNode;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.object.GetClassNode.GetPythonObjectClassNode;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.nativeaccess.NativeMemory;
import com.oracle.graal.python.runtime.sequence.storage.NativeSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.util.OverflowException;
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

    private static final TruffleLogger LOGGER = CApiLoggers.getLogger(CApiTransitions.class);

    HandleTableNativeCompanions() {
    }

    private static final class HandleTableContext extends HandleContext {
        // Zeroed or retired stubs must never resolve to a live handle.
        private static final int FIRST_VALID_INDEX = 1;
        private static final int DEFAULT_CAPACITY = 16;
        private static final int LINEAR_THRESHOLD = 1024 * 1024 / Integer.BYTES;

        private CApiNativeStub[] lookup = new CApiNativeStub[DEFAULT_CAPACITY];
        private final HandleStack freeStack = new HandleStack(DEFAULT_CAPACITY);
        private final HashMap<Long, CApiNativeStub> shadowTable;

        HandleTableContext(boolean useShadowTable) {
            shadowTable = useShadowTable ? new HashMap<>() : null;
            freeStack.pushRange(FIRST_VALID_INDEX, DEFAULT_CAPACITY);
        }

        private CApiNativeStub get(long pointer, int idx) {
            assert !USE_PINNED_NATIVE_COMPANIONS : "handle table is not used with pinned native companions";
            if (idx <= 0) {
                if (PythonContext.DEBUG_CAPI && getShadowTable(shadowTable, pointer) != null) {
                    throw CompilerDirectives.shouldNotReachHere();
                }
                return null;
            }
            CApiNativeStub result = lookup[idx];
            if (PythonContext.DEBUG_CAPI && getShadowTable(shadowTable, pointer) != result) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            return result;
        }

        /**
         * Reserves a free slot in the handle table that can later be used to store a
         * {@link PythonObjectReference} using {@link #put}. If the handle table is
         * currently too small, it will be enlarged.
         *
         * @throws OverflowException Indicates that we cannot resize the handle table anymore. This
         *             essentially indicates a Python-level MemoryError.
         */
        private int reserve() throws OverflowException {
            int idx = freeStack.pop();
            if (idx == -1) {
                idx = grow();
            }
            assert lookup[idx] == null;
            return idx;
        }

        @TruffleBoundary
        private int grow() throws OverflowException {
            int oldSize = lookup.length;
            // exponentially grow until 1 MB; then linearly grow by 1 MB
            int newSize;
            if (oldSize < DEFAULT_CAPACITY) {
                newSize = DEFAULT_CAPACITY;
            } else {
                newSize = oldSize >= LINEAR_THRESHOLD ? PythonUtils.addExact(oldSize, LINEAR_THRESHOLD) : PythonUtils.multiplyExact(oldSize, 2);
            }
            assert newSize != oldSize;
            if (LOGGER.isLoggable(Level.FINE)) {
                LOGGER.fine(String.format("Resizing native stub lookup table: %d -> %d", oldSize, newSize));
            }
            lookup = Arrays.copyOf(lookup, newSize);
            freeStack.pushRange(Math.max(oldSize, FIRST_VALID_INDEX), newSize);
            return freeStack.pop();
        }

        private int put(int idx, CApiNativeStub value, long pointer) {
            assert !USE_PINNED_NATIVE_COMPANIONS : "handle table is not used with pinned native companions";
            assert idx > 0;
            assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
            assert value instanceof PythonObject || value instanceof StubReference || CApiContext.isSpecialSingleton(value);
            assert lookup[idx] == null || lookup[idx] == value;
            lookup[idx] = value;
            if (PythonContext.DEBUG_CAPI) {
                CApiNativeStub prev = putShadowTable(shadowTable, pointer, value);
                if (prev != null && prev != value) {
                    throw CompilerDirectives.shouldNotReachHere();
                }
            }
            return idx;
        }

        private void replaceByReference(int idx, StubReference value, long pointer) {
            assert !USE_PINNED_NATIVE_COMPANIONS : "handle table is not used with pinned native companions";
            assert idx > 0;
            assert idx == value.handleTableIndex;
            assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
            assert lookup[idx] == value.get();
            lookup[idx] = value;
            if (PythonContext.DEBUG_CAPI) {
                CApiNativeStub prev = putShadowTable(shadowTable, pointer, value);
                if (prev != value.get()) {
                    throw CompilerDirectives.shouldNotReachHere();
                }
            }
        }

        private CApiNativeStub remove(int idx) {
            if (USE_PINNED_NATIVE_COMPANIONS) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            assert idx >= FIRST_VALID_INDEX;
            CApiNativeStub result = lookup[idx];
            assert result instanceof StubReference || result instanceof PythonObject || CApiContext.isSpecialSingleton(result);
            lookup[idx] = null;
            freeStack.push(idx);
            if (PythonContext.DEBUG_CAPI && removeShadowTable(shadowTable, result) != result) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            return result;
        }

        @TruffleBoundary
        private static <T> T putShadowTable(HashMap<Long, T> table, long pointer, T ref) {
            return table.put(pointer, ref);
        }

        @TruffleBoundary
        private static <T> T removeShadowTable(HashMap<Long, T> table, Object refOrWrapper) {
            if (refOrWrapper instanceof StubReference ref) {
                return table.remove(ref.pointer);
            } else if (refOrWrapper instanceof PythonObject pythonObject) {
                return table.remove(pythonObject.getNativePointer());
            }
            throw CompilerDirectives.shouldNotReachHere("Handle table must contain StubReference or PythonObject");
        }

        @TruffleBoundary
        private static <T> T getShadowTable(HashMap<Long, T> table, long pointer) {
            return table.get(pointer);
        }

    }

    @Override
    HandleContext createHandleContext(boolean useShadowTable) {
        return new HandleTableContext(useShadowTable);
    }

    @Override
    public Object getDebugId(PythonContext context, Object object) {
        if (object instanceof PythonObject pythonObject && HandlePointerConverter.pointsToPyHandleSpace(pythonObject.getNativePointer())) {
            long stub = HandlePointerConverter.pointerToStub(pythonObject.getNativePointer());
            return readIntField(stub, CFields.GraalPyObject__handle_table_index__i);
        }
        return -1;
    }

    @Override
    public boolean isStrongDebugReference(Node node, PythonContext context, Object id) {
        if (!(id instanceof Integer index)) {
            throw PRaiseNode.raiseStatic(node, PythonBuiltinClassType.TypeError);
        }
        HandleTableContext state = (HandleTableContext) context.handleContext;
        CApiNativeStub ref = index >= HandleTableContext.FIRST_VALID_INDEX && index < state.lookup.length ? state.lookup[index] : null;
        return ref instanceof PythonAbstractObject || ref instanceof StubReference reference && reference.isStrongReference();
    }

    /** Weak reference for a table-backed stub; the cached index never leaves this backend. */
    private static final class StubReference extends PythonObjectReference implements CApiNativeStub {
        private final int handleTableIndex;

        StubReference(HandleContext context, PythonObject referent, long pointer, int handleTableIndex, boolean gc) {
            this(context, referent, pointer, handleTableIndex, gc, false);
        }

        StubReference(HandleContext context, PythonObject referent, long pointer, int handleTableIndex, boolean gc, boolean strong) {
            super(context, referent, strong, pointer, gc);
            assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
            assert handleTableIndex >= HandleTableContext.FIRST_VALID_INDEX;
            this.handleTableIndex = handleTableIndex;
            if (LOGGER.isLoggable(Level.FINE)) {
                LOGGER.fine(PythonUtils.formatJString("new %s at handle index %d", this, handleTableIndex));
            }
        }

        @Override
        void onCollected(PythonContext context, ArrayList<Long> referencesToBeFreed) {
            HandleTableContext state = (HandleTableContext) context.handleContext;
            assert state.get(pointer, handleTableIndex) != null : Long.toHexString(pointer);
            boolean isLoggableFiner = LOGGER.isLoggable(Level.FINER);
            if (isLoggableFiner) {
                LOGGER.finer(PythonUtils.formatJString("releasing native stub lookup for managed object 0x%x => %s", pointer, this));
            }
            state.remove(handleTableIndex);
            long stubPointer = HandlePointerConverter.pointerToStub(pointer);
            long newRefCount = subNativeRefCount(stubPointer, MANAGED_REFCNT);
            if (newRefCount == 0) {
                if (isLoggableFiner) {
                    LOGGER.finer(PythonUtils.formatJString("No more references for %s (refcount->0): freeing native stub", this));
                }
                NativeCompanions.get().free(context.getCApiContext(), pointer, gc);
            } else {
                if (isLoggableFiner) {
                    LOGGER.finer(PythonUtils.formatJString("Some native references to %s remain (refcount=%d): not freeing native stub yet", this, newRefCount));
                }
                // Mixed cycles may outlive the managed referent. Retire the handle before its
                // slot is reused, and untrack the remaining stub so native GC cannot traverse it.
                writeIntField(stubPointer, CFields.GraalPyObject__handle_table_index__i, 0);
                assert gc;
                GCListRemoveNode.executeUncached(stubPointer);
            }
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
        boolean gc = (getTypeFlagsNode.execute(inliningTarget, type) & TypeFlags.HAVE_GC) != 0;

        /*
         * At this point, we would commonly expect that 'pythonObject.getRefCount() ==
         * MANAGED_REFCNT'. However, in order to break reference cycles with managed objects, we
         * make references weak even if that is not the case. So, for all non-gc objects, we
         * strongly expect MANAGED_REFCNT.
         */
        assert gc || pythonObject.getRefCount() == MANAGED_REFCNT;

        PythonContext context = PythonContext.get(inliningTarget);
        if (transition == OwnershipTransition.RETURN_TO_MANAGED) {
            // Native views install a StubReference and cannot reach this eager reclamation path.
            if (pythonObject instanceof PString stringObject && !stringObject.isMaterialized()) {
                /*
                 * The native companion is about to be released, so materialization must not
                 * keep a view of GraalPyUnicodeObject.data.
                 */
                stringMaterializeNode.execute(inliningTarget, stringObject, true);
            }
            // clear all links between the managed and the native companion object
            writeIntField(untaggedPointer, CFields.GraalPyObject__handle_table_index__i, 0);
            Object removed = ((HandleTableContext) handleContext).remove(handleTableIndex);
            assert pythonObject == removed;
            pythonObject.clearNativePointer();
            NativeCompanions.get().free(context.getCApiContext(), taggedPointer, isGcProfile.profile(inliningTarget, gc));
        } else {
            /*
             * The reference should be weak but we may not release the native object stub. We
             * need to create a PythonObjectReference.
             */
            StubReference pythonObjectReference = new StubReference(handleContext, pythonObject, taggedPointer, handleTableIndex, gc);
            ((HandleTableContext) handleContext).replaceByReference(handleTableIndex, pythonObjectReference, taggedPointer);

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
            if ((pythonObjectReference = pythonObject.getNativeObjectReference()) != null) {
                hasWeakRef.enter(inliningTarget);
                pythonObjectReference.transitionOwnership(inliningTarget, ownership, transition, gcTrackNode, gcListRemoveNode);
                Reference.reachabilityFence(pythonObject);
            } else if (ownership != Ownership.NATIVE_OWNED) {
                // The table still holds the referent directly.

                assert !USE_PINNED_NATIVE_COMPANIONS;

                HandleContext handleContext = PythonContext.get(inliningTarget).handleContext;
                long untaggedPointer = HandlePointerConverter.pointerToStub(taggedPointer);
                int handleTableIndex = readIntField(untaggedPointer, CFields.GraalPyObject__handle_table_index__i);
                assert ((HandleTableContext) handleContext).get(taggedPointer, handleTableIndex) == pythonObject;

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

            CApiNativeStub ref = ((HandleTableContext) handleContext).get(taggedPointer, handleTableIndex);
            if (ref instanceof StubReference pythonObjectReference) {
                hasWeakRef.enter(inliningTarget);
                pythonObjectReference.transitionOwnership(inliningTarget, ownership, transition, gcTrackNode, gcListRemoveNode);
            } else if (ownership != Ownership.NATIVE_OWNED) {
                // no PythonObjectReference in the handle table -> reference is strong

                /*
                 * At this point, it must be a PythonObject because all PythonAbstractObjects that
                 * are not PythonObject (e.g. PEllipsis and such) are immortal and cannot be made
                 * weak.
                 */
                assert ref instanceof PythonObject;
                PythonObject pythonObject = (PythonObject) ref;
                assert pythonObject.getNativeObjectReference() == null;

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
        HandleTableContext state = (HandleTableContext) context.handleContext;

        for (int i = HandleTableContext.FIRST_VALID_INDEX; i < state.lookup.length; i++) {
            CApiNativeStub ref = state.lookup[i];
            // not all slots of the handle table are currently used
            if (ref == null) {
                continue;
            }

            assert ref instanceof PythonObject || ref instanceof StubReference || CApiContext.isSpecialSingleton(ref);

            state.remove(i);
            if (ref instanceof StubReference pythonObjectReference) {
                free(context.getCApiContext(), pythonObjectReference.pointer, pythonObjectReference.gc);
            } else if (ref instanceof PythonObject pythonObject) {
                long pointer = pythonObject.getNativePointer();
                pythonObject.clearNativePointer();
                Object type = GetClassNode.executeUncached(pythonObject);
                boolean isGc = (GetTypeFlagsNode.executeUncached(type) & TypeFlags.HAVE_GC) != 0;
                // all pointers in the handle table need to be tagged pointers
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
        ((HandleTableContext) context.getContext().handleContext).remove(index);
        assert index <= 0 || ((HandleTableContext) context.getContext().handleContext).get(pointer, index) == null;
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
            boolean gc = isGcProfile.profile(inliningTarget, (getTypeFlagsNode.execute(inliningTarget, type) & TypeFlags.HAVE_GC) != 0);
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
    public Object getUnicodeDataOwner(PString string) {
        return string;
    }

    @Override
    @TruffleBoundary
    public void prepareUnicodeDataView(PString string) {
        PythonContext context = PythonContext.get(null);
        assert context.ownsGil();
        if (string.getNativeObjectReference() == null) {
            /*
             * A native view can outlive the original PString reference. Register cleanup now so
             * RETURN_TO_MANAGED cannot eagerly free its buffer. The view retains the PString,
             * and normal reference-queue cleanup releases the stub after both become unreachable.
             * Preserve any native ownership root when replacing the direct table entry.
             */
            long pointer = string.getNativePointer();
            assertCompanionPointer(pointer);
            int index = readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
            boolean gc = (GetTypeFlagsNode.executeUncached(GetClassNode.executeUncached(string)) & TypeFlags.HAVE_GC) != 0;
            boolean strong = Ownership.fromRefCount(string.getRefCount()).requiresNativeRoot();
            StubReference reference = new StubReference(context.handleContext, string, pointer, index, gc, strong);
            ((HandleTableContext) context.handleContext).replaceByReference(index, reference, pointer);
        }
    }

    @Override
    public boolean isFreed(PythonContext context, long pointer) {
        assertCompanionPointer(pointer);
        int index = readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
        /*
         * A cleared weak referent does not mean its native stub was freed. Queue polling
         * releases the managed refcount later, and native owners may keep the stub alive
         * even after its handle is retired (index zero). Only a missing registration for
         * an unretired handle indicates a freed stub.
         */
        return index != 0 && ((HandleTableContext) context.handleContext).get(pointer, index) == null;
    }

    @Override
    PythonAbstractObject load(PythonContext context, long pointer, boolean allowMissing) {
        CApiNativeStub reference = lookup(context, pointer);
        if (reference instanceof PythonAbstractObject object) {
            return object;
        } else if (reference instanceof StubReference weak) {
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
        } else if (reference instanceof StubReference weak) {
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
        return ((HandleTableContext) context.handleContext).get(pointer, index);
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
                int idx = ((HandleTableContext) handleContext).reserve();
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
                    ref = new StubReference(handleContext, (PythonObject) object, taggedPointer, idx, gc);
                }
                ((HandleTableContext) handleContext).put(idx, ref, taggedPointer);
            } catch (OverflowException e) {
                /*
                 * The OverflowException may be thrown when reserving a handle-table slot and indicates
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
