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

import static com.oracle.graal.python.builtins.objects.PythonAbstractObject.NATIVE_POINTER_FREED;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PollingState.RQ_DISABLED_PERMANENT;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PollingState.RQ_DISABLED_TEMP;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PollingState.RQ_POLLING;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PollingState.RQ_READY;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PollingState.RQ_UNINITIALIZED;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readIntField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writeDoubleField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writeIntField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writeLongField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writePtrField;
import static com.oracle.graal.python.builtins.objects.object.PythonObject.IMMORTAL_REFCNT;
import static com.oracle.graal.python.builtins.objects.object.PythonObject.MANAGED_REFCNT;
import static com.oracle.graal.python.nodes.StringLiterals.T_STRICT;
import static com.oracle.graal.python.nodes.StringLiterals.T_UTF8;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.NULLPTR;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.free;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.mallocPtrArray;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.writePtrArrayElements;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map.Entry;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import org.graalvm.nativeimage.ImageInfo;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.modules.CodecsModuleBuiltins;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.capsule.PyCapsule;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.cext.PythonNativeClass;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.GCListRemoveNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.PyObjectGCDelNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiGCSupport.PyObjectGCTrackNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CExtNodes.EnsurePythonObjectNode;
import com.oracle.graal.python.builtins.objects.cext.capi.CExtNodes.FromCharPointerNode;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionInvoker;
import com.oracle.graal.python.builtins.objects.cext.capi.GraalPyVarObject;
import com.oracle.graal.python.builtins.objects.cext.capi.NativeCAPISymbol;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.AllocateNativeObjectStubNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.FirstToNativeNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.NativeToPythonClassInternalNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.NativeToPythonClassNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.NativeToPythonInternalNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.NativeToPythonNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.NativeToPythonReturnNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.NativeToPythonTransferNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.PythonToNativeInternalNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.PythonToNativeNewRefNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitionsFactory.PythonToNativeNodeGen;
import com.oracle.graal.python.builtins.objects.cext.common.CExtCommonNodes;
import com.oracle.graal.python.builtins.objects.cext.common.CExtToJavaNode;
import com.oracle.graal.python.builtins.objects.cext.common.CExtToNativeNode;
import com.oracle.graal.python.builtins.objects.cext.common.HandleStack;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructs;
import com.oracle.graal.python.builtins.objects.floats.PFloat;
import com.oracle.graal.python.builtins.objects.getsetdescriptor.DescriptorDeleteMarker;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.str.StringNodes.StringMaterializeNode;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.builtins.objects.type.PythonAbstractClass;
import com.oracle.graal.python.builtins.objects.type.PythonBuiltinClass;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeFlags;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetTypeFlagsNode;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.nodes.object.GetClassNode.GetPythonObjectClassNode;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonContext.PythonThreadState;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.nativeaccess.NativeMemory;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.storage.NativeSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage.StorageType;
import com.oracle.graal.python.util.CharsetMapping;
import com.oracle.graal.python.util.OverflowException;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.profiles.InlinedExactClassProfile;
import com.oracle.truffle.api.strings.TruffleString;

import sun.misc.Unsafe;

public abstract class CApiTransitions {

    // if != 0: GC every X C API calls
    private static final int GCALot = Integer.getInteger("python.GCALot", 0);
    // wait X calls before first GC
    private static final int GCALotWait = Integer.getInteger("python.GCALotWait", 0);
    private static long GCALotTotalCounter = 0;
    private static int GCALotCounter = 0;

    private static final TruffleLogger LOGGER = CApiContext.getLogger(CApiTransitions.class);

    enum PollingState {
        /** startup barrier not finished yet, polling must not run */
        RQ_UNINITIALIZED,

        /** normal steady state, polling allowed */
        RQ_READY,

        /** one thread is currently polling */
        RQ_POLLING,

        /** temporarily disabled by GraalPyPrivate_DisableReferneceQueuePolling */
        RQ_DISABLED_TEMP,

        /** shutdown/finalization, end state */
        RQ_DISABLED_PERMANENT
    }

    private CApiTransitions() {
    }

    // transfer: steal or borrow reference

    public static final class HandleContext {
        /**
         * Never use handle table index '0' to avoid that zeroed memory accidentally maps to some
         * valid object.
         */
        private static final int FIRST_VALID_INDEX = 1;
        private static final int DEFAULT_CAPACITY = 16;

        /** Threshold used to switch from exponential to linear growth. */
        private static final int LINEAR_THRESHOLD = 1024 * 1024 / Integer.BYTES;

        public HandleContext(boolean useShadowTable) {
            nativeStubLookupShadowTable = !ImageInfo.inImageCode() && useShadowTable ? new HashMap<>() : null;
            nativeStubLookup = new CApiNativeStub[DEFAULT_CAPACITY];
            nativeStubLookupFreeStack = new HandleStack(DEFAULT_CAPACITY);
            nativeStubLookupFreeStack.pushRange(FIRST_VALID_INDEX, DEFAULT_CAPACITY);
            nativeTypeLookup = new IdReference<?>[DEFAULT_CAPACITY];

            GraalPyVarObject head = new GraalPyVarObject();
            head.prev = head;
            head.next = head;
            keepAliveListHead = head;
        }

        public final ArrayList<Long> referencesToBeFreed = new ArrayList<>();
        public final HashMap<Long, IdReference<?>> nativeLookup = new HashMap<>();
        public final ConcurrentHashMap<Long, Long> nativeWeakRef = new ConcurrentHashMap<>();

        public IdReference<?>[] nativeTypeLookup;

        private final HashMap<Long, CApiNativeStub> nativeStubLookupShadowTable;
        public CApiNativeStub[] nativeStubLookup;
        public final HandleStack nativeStubLookupFreeStack;
        public final GraalPyVarObject keepAliveListHead;

        public final Set<NativeStorageReference> nativeStorageReferences = new HashSet<>();
        public final Set<PyCapsuleReference> pyCapsuleReferences = new HashSet<>();

        public final ReferenceQueue<Object> referenceQueue = new ReferenceQueue<>();

        public final ReferenceQueueCoordinator referenceQueueCoordinator = new ReferenceQueueCoordinator();

        volatile PollingState referenceQueuePollingState = RQ_UNINITIALIZED;

        long referenceQueueWatcherDrains;
        long referenceQueueForcedDrains;
        long referenceQueueReferencesDrained;

        @TruffleBoundary
        public static <T> T putShadowTable(HashMap<Long, T> table, long pointer, T ref) {
            return table.put(pointer, ref);
        }

        @TruffleBoundary
        public static <T> T removeShadowTable(HashMap<Long, T> table, long pointer) {
            return table.remove(pointer);
        }

        @TruffleBoundary
        public static <T> T removeShadowTable(HashMap<Long, T> table, Object refOrWrapper) {
            if (refOrWrapper instanceof PythonObjectReference ref) {
                return table.remove(ref.pointer);
            } else if (refOrWrapper instanceof PythonObject pythonObject) {
                return table.remove(pythonObject.getNativePointer());
            }
            throw CompilerDirectives.shouldNotReachHere("Handle table must contain PythonObjectReference or PythonAbstractObjectNativeWrapper");
        }

        @TruffleBoundary
        public static <T> T getShadowTable(HashMap<Long, T> table, long pointer) {
            return table.get(pointer);
        }

        public static boolean isValidHandleTableIndex(long handleTableIndex) {
            return handleTableIndex >= FIRST_VALID_INDEX;
        }
    }

    private static HandleContext getContext() {
        return PythonContext.get(null).handleContext;
    }

    public abstract static class IdReference<T> extends WeakReference<T> {

        public IdReference(HandleContext handleContext, T referent) {
            super(referent, handleContext.referenceQueue);
        }

    }

    /**
     * Marker interface for types that can be looked up.
     */
    public interface CApiNativeStub {
    }

    /**
     * A weak and unique reference to a native wrapper of a reference counted managed object.
     */
    public static final class PythonObjectReference extends IdReference<PythonObject> implements CApiNativeStub {
        /**
         * This reference forces the wrapper to remain alive, and can be set to null when the
         * refcount falls to {@link PythonObject#MANAGED_REFCNT}.
         */
        private PythonObject strongReference;
        private final long pointer;

        /**
         * The index in the lookup table, where this reference is stored. This duplicates the native
         * field {@link CFields#GraalPyObject__handle_table_index__i} in order to save reading the
         * native field if we already have the reference object. The value may be {@code -1} in
         * which case it means that {@link #pointer} is not a tagged pointer but a pointer to some
         * other off-heap memory (e.g. {@code PyTypeObject} or other Python structs).
         */
        private final int handleTableIndex;

        /**
         * Indicates if the native memory {@link #pointer} was allocated from Java using
         * {@link NativeMemory#malloc(long)} and thus must be freed using
         * {@link NativeMemory#free(long)}. For any {@link PythonObjectReference} the last
         * collection is always on the Java side, since the native side can only drop the ob_refcnt
         * to {@link PythonObject#MANAGED_REFCNT} at which point the {@link #strongReference} is
         * removed and the Java GC will eventually get to collect the object and enqueue this
         * reference. At that point, we need to make a decision how to free the native memory. For
         * example, for managed classes we allocated a complete type struct from Java
         * ({@link FirstToNativeNode#doPythonManagedClass}), or for any managed object that is
         * represented with a stub we also allocate that stub from Java
         * ({@link AllocateNativeObjectStubNode}). These subsequently must be freed from Java as
         * well. If this field is false, however, it means the memory was allocated through C in
         * some way (presumably {@code PyObject_Malloc}, via the type's {@code tp_alloc}). So when
         * the reference is collected we dealloc using {@code GraalPyPrivate_BulkDealloc} which
         * calls the right API.
         */
        private final boolean allocatedFromJava;
        private final boolean gc;

        private PythonObjectReference(HandleContext handleContext, PythonObject referent, boolean strong, long pointer, int handleTableIndex, boolean allocatedFromJava, boolean gc) {
            super(handleContext, referent);
            if (ImageInfo.inImageRuntimeCode() && handleTableIndex != -1) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            this.pointer = pointer;
            this.strongReference = strong ? referent : null;
            referent.ref = this;
            this.handleTableIndex = handleTableIndex;
            this.allocatedFromJava = allocatedFromJava;
            this.gc = gc;
            if (LOGGER.isLoggable(Level.FINE)) {
                LOGGER.fine(PythonUtils.formatJString("new %s", this));
            }
        }

        static PythonObjectReference createStub(HandleContext handleContext, PythonObject referent, boolean strong, long pointer, int idx, boolean gc) {
            assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
            assert ImageInfo.inImageRuntimeCode() || idx >= 0;
            return new PythonObjectReference(handleContext, referent, strong, pointer, idx, true, gc);
        }

        static PythonObjectReference createReplacement(HandleContext handleContext, PythonObject referent, long pointer, boolean allocatedFromJava) {
            assert !HandlePointerConverter.pointsToPyHandleSpace(pointer);
            return new PythonObjectReference(handleContext, referent, true, pointer, -1, allocatedFromJava, false);
        }

        public boolean isStrongReference() {
            return strongReference != null;
        }

        public void setStrongReference(PythonObject object) {
            strongReference = object;
        }

        public int getHandleTableIndex() {
            if (ImageInfo.inImageRuntimeCode()) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            return handleTableIndex;
        }

        public boolean isAllocatedFromJava() {
            return allocatedFromJava;
        }

        @Override
        @TruffleBoundary
        public String toString() {
            String type = strongReference != null ? "strong" : "weak";
            PythonObject referent = get();
            return String.format("PythonObjectReference<0x%x,%s,%s,id=%d>", pointer, type, referent != null ? referent : "freed", handleTableIndex);
        }
    }

    /**
     * A weak and unique reference to a native object (not directly the pointer but the
     * {@link PythonAbstractNativeObject} wrapper).
     */
    public static final class NativeObjectReference extends IdReference<PythonAbstractNativeObject> {

        final long pointer;

        public NativeObjectReference(HandleContext handleContext, PythonAbstractNativeObject referent, long pointer) {
            super(handleContext, referent);
            this.pointer = pointer;
            referent.ref = this;
            assert (pointer & 7) == 0;
            if (LOGGER.isLoggable(Level.FINE)) {
                logNew();
            }
        }

        /*
         * Only use from a thread with attached context!
         */
        @TruffleBoundary
        private void logNew() {
            PythonAbstractNativeObject referent = get();
            LOGGER.fine(String.format("NativeObjectReference<0x%x,%s>", pointer, referent != null ? referent.toStringWithContext() : "freed"));
        }

        @Override
        @TruffleBoundary
        public String toString() {
            PythonAbstractNativeObject referent = get();
            return String.format("NativeObjectReference<0x%x,%s>", pointer, referent != null ? referent : "freed");
        }
    }

    public static final class NativeStorageReference extends IdReference<Object> {
        private final SequenceStorage.StorageType type;
        private long ptr;
        private int size;

        public NativeStorageReference(HandleContext handleContext, NativeSequenceStorage storage) {
            this(handleContext, storage, storage.getElementType(), storage.getPtr(), storage.length());
        }

        public NativeStorageReference(HandleContext handleContext, Object referent, SequenceStorage.StorageType type, long ptr, int size) {
            super(handleContext, referent);
            this.type = type;
            this.ptr = ptr;
            this.size = size;
            if (LOGGER.isLoggable(Level.FINE)) {
                LOGGER.fine(PythonUtils.formatJString("new %s", toString()));
            }
        }

        public long getPtr() {
            return ptr;
        }

        public void setPtr(long ptr) {
            this.ptr = ptr;
        }

        public int getSize() {
            return size;
        }

        public void setSize(int size) {
            this.size = size;
        }

        @Override
        @TruffleBoundary
        public String toString() {
            return String.format("NativeStorageReference<0x%x, %d>", ptr, size);
        }
    }

    @TruffleBoundary
    public static void registerNativeSequenceStorage(NativeSequenceStorage storage) {
        assert PythonContext.get(null).ownsGil();
        HandleContext handleContext = getContext();
        NativeStorageReference ref = new NativeStorageReference(handleContext, storage);
        handleContext.nativeStorageReferences.add(ref);
        storage.setReference(ref);
    }

    @TruffleBoundary
    public static NativeStorageReference registerNativeStorage(PythonContext context, Object referent, long ptr, int size) {
        assert context.ownsGil();
        HandleContext handleContext = context.handleContext;
        NativeStorageReference ref = new NativeStorageReference(handleContext, referent, StorageType.Byte, ptr, size);
        handleContext.nativeStorageReferences.add(ref);
        return ref;
    }

    public static final class PyCapsuleReference extends IdReference<PyCapsule> {
        private final PyCapsule.CapsuleData data;

        public PyCapsuleReference(HandleContext handleContext, PyCapsule capsule) {
            super(handleContext, capsule);
            data = capsule.getData();
            if (LOGGER.isLoggable(Level.FINE)) {
                LOGGER.fine(PythonUtils.formatJString("new %s", toString()));
            }
        }

        @Override
        @TruffleBoundary
        public String toString() {
            return String.format("PyCapsuleReference<%s>", data);
        }
    }

    @TruffleBoundary
    public static PyCapsuleReference registerPyCapsuleDestructor(PyCapsule capsule) {
        assert PythonContext.get(null).ownsGil();
        HandleContext handleContext = getContext();
        PyCapsuleReference ref = new PyCapsuleReference(handleContext, capsule);
        handleContext.pyCapsuleReferences.add(ref);
        return ref;
    }

    /**
     * Synchronously drains the reference queue on the current Python thread while it owns the
     * GIL. If there is no watcher, the queue is polled directly. Otherwise, the coordinator
     * interrupts a watcher blocked in {@link ReferenceQueue#remove()}, waits until it has left the
     * remove operation, and transfers exclusive ownership to this thread by changing its state to
     * {@code DRAINING}. If the watcher removed a reference before observing the interrupt, that
     * reference is preserved in the coordinator state and processed before the remaining queue is
     * polled. Finally, ownership is returned and the watcher is resumed. Draining is still subject
     * to the reference-queue polling state and is skipped while polling is disabled or unsafe.
     */
    @SuppressWarnings("try")
    public static int drainReferenceQueueNow(PythonContext context) {
        if (!PythonOptions.AUTOMATIC_ASYNC_ACTIONS || context.handleContext.referenceQueueCoordinator.getState() == ReferenceQueueCoordinator.State.INACTIVE) {
            return pollReferenceQueue(context, null, false);
        }
        return pollReferenceQueue(context, null, true);
    }

    @TruffleBoundary
    @SuppressWarnings("try")
    private static int pollReferenceQueue(PythonContext context, Reference<?> handoff, boolean force) {
        HandleContext handleContext = context.handleContext;
        boolean coordinated = false;
        boolean watcherHandoff = false;
        try {
            if (handleContext.referenceQueuePollingState != RQ_READY) {
                return 0;
            }
            /*
             * Polling the reference queue may deallocate native GC objects and therefore re-enter
             * native code paths that use '_PyThreadState_GET()' to obtain the current thread's GC
             * state. So, we may only poll once the current thread has installed its native
             * 'tstate_current' pointer.
             */
            if (!context.getThreadState(context.getLanguage()).isNativeThreadStateInitialized()) {
                return 0;
            }
            try (GilNode.UncachedAcquire ignored = GilNode.uncachedAcquire()) {
                if (handleContext.referenceQueuePollingState != RQ_READY) {
                    return 0;
                }
                if (!context.getThreadState(context.getLanguage()).isNativeThreadStateInitialized()) {
                    return 0;
                }
                /*
                 * Do not claim a watcher handoff until all conditions that can defer polling have
                 * been checked. The watcher has already removed this reference from the queue, so
                 * restoring the coordinator state after an unused claim would otherwise lose the
                 * reference permanently.
                 */
                Reference<?> firstReference = null;
                if (handoff != null) {
                    firstReference = handleContext.referenceQueueCoordinator.beginWatcherDrain(handoff);
                    if (firstReference == null) {
                        return 0;
                    }
                    coordinated = true;
                    watcherHandoff = true;
                } else if (force) {
                    Object previousState = handleContext.referenceQueueCoordinator.beginForcedDrain(context.getLanguage().unavailableSafepointLocation);
                    if (previousState == null) {
                        return 0;
                    }
                    coordinated = true;
                    if (previousState instanceof Reference<?> reference) {
                        firstReference = reference;
                    }
                }
                if (watcherHandoff) {
                    handleContext.referenceQueueWatcherDrains++;
                } else {
                    handleContext.referenceQueueForcedDrains++;
                }
                ReferenceQueue<Object> queue = handleContext.referenceQueue;
                int count = 0;
                long start = 0;
                boolean polling = false;
                ArrayList<Long> referencesToBeFreed = handleContext.referencesToBeFreed;
                try {
                    Reference<?> entry = firstReference;
                    while (true) {
                        if (entry == null) {
                            entry = queue.poll();
                        }
                        if (entry == null) {
                            if (count > 0) {
                                assert handleContext.referenceQueuePollingState == RQ_POLLING || handleContext.referenceQueuePollingState == RQ_DISABLED_PERMANENT;
                                releaseNativeObjects(context, referencesToBeFreed);
                            }
                            handleContext.referenceQueueReferencesDrained += count;
                            if (count > 0) {
                                logReferenceQueueDrain(handleContext, watcherHandoff, count, start);
                            }
                            return 0;
                        }
                        if (count == 0) {
                            assert handleContext.referenceQueuePollingState == RQ_READY;
                            handleContext.referenceQueuePollingState = RQ_POLLING;
                            polling = true;
                            start = System.nanoTime();
                        } else {
                            assert handleContext.referenceQueuePollingState == RQ_POLLING;
                        }
                        count++;
                        Reference<?> currentEntry = entry;
                        entry = null;
                        if (LOGGER.isLoggable(Level.FINE)) {
                            LOGGER.fine(PythonUtils.formatJString("releasing %s, no remaining managed references", currentEntry));
                        }
                        boolean isLoggableFiner = LOGGER.isLoggable(Level.FINER);
                        if (currentEntry instanceof PythonObjectReference reference) {
                            if (HandlePointerConverter.pointsToPyHandleSpace(reference.pointer)) {
                                assert !ImageInfo.inImageRuntimeCode();
                                assert !HandlePointerConverter.pointsToPyIntHandle(reference.pointer);
                                assert !HandlePointerConverter.pointsToPyFloatHandle(reference.pointer);

                                if (isLoggableFiner) {
                                    LOGGER.finer(PythonUtils.formatJString("releasing native stub lookup for managed object 0x%x => %s", reference.pointer, reference));
                                }
                                assert nativeStubLookupGet(handleContext, reference.pointer, reference.handleTableIndex) != null : Long.toHexString(reference.pointer);
                                nativeStubLookupRemove(handleContext, reference);
                                /*
                                 * We may only free native object stubs if their reference count is
                                 * zero. We cannot free other structs (e.g. PyDateTime_CAPI) because we
                                 * don't know if they are still used from native code. Those must be
                                 * free'd at context finalization.
                                 */
                                long stubPointer = HandlePointerConverter.pointerToStub(reference.pointer);
                                long newRefCount = subNativeRefCount(stubPointer, MANAGED_REFCNT);
                                if (newRefCount == 0) {
                                    if (isLoggableFiner) {
                                        LOGGER.finer(PythonUtils.formatJString("No more references for %s (refcount->0): freeing native stub", reference));
                                    }
                                    freeNativeStub(context.getCApiContext(), reference);
                                } else {
                                    if (isLoggableFiner) {
                                        LOGGER.finer(PythonUtils.formatJString("Some native references to %s remain (refcount=%d): not freeing native stub yet", reference, newRefCount));
                                    }
                                    /*
                                     * In this case, the object is no longer referenced from managed but
                                     * still from native code (since the reference count is greater 0).
                                     * This case is possible if there are reference cycles that include
                                     * managed objects. We overwrite field
                                     * 'CFields.GraalPyObject__handle_table_index' to avoid incorrect
                                     * reuse of the ID which could resolve to another object.
                                     */
                                    writeIntField(stubPointer, CFields.GraalPyObject__handle_table_index__i, 0);
                                    // this can only happen if the object is a GC object
                                    assert reference.gc;
                                    /*
                                     * Since the managed object is already dead (only the native object
                                     * stub is still alive), we need to remove the object from its
                                     * current GC list. Otherwise, the Python GC would try to traverse
                                     * the object on the next collection which would lead to a crash.
                                     */
                                    GCListRemoveNode.executeUncached(stubPointer);
                                }
                            } else {
                                assert nativeLookupGet(handleContext, reference.pointer) != null : Long.toHexString(reference.pointer);
                                if (isLoggableFiner) {
                                    LOGGER.finer(PythonUtils.formatJString("releasing native stub lookup for managed object with replacement %x => %s", reference.pointer, reference));
                                }
                                if (nativeLookupRemove(handleContext, reference.pointer) != null) {
                                    // The reference was still in our lookup table, it was not otherwise
                                    // freed and we can process it now.
                                    if (reference.isAllocatedFromJava()) {
                                        if (isLoggableFiner) {
                                            LOGGER.finer(PythonUtils.formatJString("freeing managed object %s replacement", reference));
                                        }
                                        freeNativeStruct(reference);
                                    } else {
                                        referencesToBeFreed.add(reference.pointer);
                                    }
                                } else {
                                    // This handle was removed from the native lookup table before,
                                    // probably during an explicit collection. This can happen during
                                    // shutdown when tp_dealloc is called for some objects and that
                                    // causes upcalls and reference queue polling on references that
                                    // were already removed and had their memory freed
                                }
                            }
                        } else if (currentEntry instanceof NativeObjectReference reference) {
                            if (nativeLookupRemove(handleContext, reference.pointer, reference)) {
                                // The reference was still in our lookup table, it was not otherwise
                                // freed and we can process it now
                                if (isLoggableFiner) {
                                    LOGGER.finer(PythonUtils.formatJString("releasing native lookup for native object %x => %s", reference.pointer, reference));
                                }
                                processNativeObjectReference(reference, referencesToBeFreed);
                            }
                        } else if (currentEntry instanceof NativeStorageReference reference) {
                            handleContext.nativeStorageReferences.remove(reference);
                            processNativeStorageReference(reference);
                        } else if (currentEntry instanceof PyCapsuleReference reference) {
                            handleContext.pyCapsuleReferences.remove(reference);
                            processPyCapsuleReference(reference);
                        }
                    }
                } finally {
                    if (polling && handleContext.referenceQueuePollingState == RQ_POLLING) {
                        handleContext.referenceQueuePollingState = RQ_READY;
                    }
                }
            }
        } finally {
            if (coordinated) {
                handleContext.referenceQueueCoordinator.finishDrain();
            }
        }
    }

    private static void logReferenceQueueDrain(HandleContext handleContext, boolean watcherHandoff, int count, long start) {
        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(PythonUtils.formatJString(
                            "native reference queue drain reason=%s drained=%d time=%dms totals={watcher-drains=%d, forced-drains=%d, references-drained=%d}",
                            watcherHandoff ? "watcher" : "forced", count, (System.nanoTime() - start) / 1000000,
                            handleContext.referenceQueueWatcherDrains, handleContext.referenceQueueForcedDrains,
                            handleContext.referenceQueueReferencesDrained));
        }
    }

    /**
     * Subtracts {@link PythonObject#MANAGED_REFCNT} from the object's reference count and if it is
     * then {@code 0}, it puts the pointer into the list of references to be freed. Therefore, this
     * method neither frees any native memory nor runs any object destructor (guest code).
     */
    private static void processNativeObjectReference(NativeObjectReference reference, ArrayList<Long> referencesToBeFreed) {
        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(PythonUtils.formatJString("releasing %s", reference.toString()));
        }
        if (subNativeRefCount(reference.pointer, MANAGED_REFCNT) == 0) {
            referencesToBeFreed.add(reference.pointer);
        }
    }

    /**
     * Calls function {@link NativeCAPISymbol#FUN_OBJECT_ARRAY_RELEASE} to decrement the reference
     * counts of the stored objects by one and frees the native array. Therefore, this operation may
     * run guest code because if the stored objects where exclusively owned by this storage, then
     * they will be freed by calling the element object's destructor.
     */
    private static void processNativeStorageReference(NativeStorageReference reference) {
        /*
         * Note: 'reference.size' may be zero if the storage has already been cleared by the Python
         * GC.
         */
        if (reference.type == StorageType.Generic && reference.size > 0) {
            try {
                ExternalFunctionInvoker.invokeOBJECT_ARRAY_RELEASE(
                                CApiContext.getNativeSymbol(null, NativeCAPISymbol.FUN_OBJECT_ARRAY_RELEASE).getAddress(), reference.ptr,
                                reference.size);
            } catch (Throwable t) {
                throw CompilerDirectives.shouldNotReachHere(t);
            }
        }
        assert reference.ptr != NULLPTR;
        freeNativeStorage(reference);
    }

    private static void processPyCapsuleReference(PyCapsuleReference reference) {
        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(PythonUtils.formatJString("releasing %s", reference.toString()));
        }
        if (reference.data.getDestructor() != NULLPTR) {
            // Our capsule is dead, so create a temporary copy that doesn't have a reference anymore
            PyCapsule capsule = PFactory.createCapsule(PythonLanguage.get(null), reference.data);
            assert EnsurePythonObjectNode.doesNotNeedPromotion(capsule);
            long capsulePointer = PythonToNativeInternalNode.executeUncached(capsule, false);
            try {
                ExternalFunctionInvoker.invokeGRAALPY_CAPSULE_CALL_DESTRUCTOR(
                                CApiContext.getNativeSymbol(null, NativeCAPISymbol.FUN_GRAALPY_CAPSULE_CALL_DESTRUCTOR).getAddress(),
                                capsulePointer, capsule.getDestructor());
            } catch (Throwable t) {
                throw CompilerDirectives.shouldNotReachHere(t);
            } finally {
                Reference.reachabilityFence(capsule);
            }
        }
    }

    /**
     * Deallocates all objects in the given collection by calling {@code _Py_Dealloc} for each
     * element. This method may therefore run arbitrary guest code and strictly requires the GIL to
     * be held at the time of invocation.
     */
    private static void releaseNativeObjects(PythonContext context, ArrayList<Long> referencesToBeFreed) {
        if (!referencesToBeFreed.isEmpty()) {
            /*
             * This needs the GIL because this will call the native objects' destructors which can
             * be arbitrary guest code.
             */
            assert context.ownsGil();
            PythonContext.PythonThreadState threadState = context.getThreadState(context.getLanguage());
            // at this point, the thread state must not have been free'd
            assert threadState.getNativePointer() != NATIVE_POINTER_FREED;
            /*
             * There can be an active exception. Since we might be calling arbitary python, we need
             * to stash it.
             */
            Object savedException = CExtCommonNodes.ReadAndClearNativeException.executeUncached(threadState);
            try {
                int size = referencesToBeFreed.size();
                if (LOGGER.isLoggable(Level.FINE)) {
                    LOGGER.fine(PythonUtils.formatJString("releasing %d NativeObjectReference instances", size));
                }
                long pointer = mallocPtrArray(size);
                for (int i = 0; i < size; i++) {
                    NativeMemory.writeLongArrayElement(pointer, i, referencesToBeFreed.get(i));
                }
                try {
                    ExternalFunctionInvoker.invokeBULK_DEALLOC(
                                    CApiContext.getNativeSymbol(null, NativeCAPISymbol.FUN_BULK_DEALLOC).getAddress(), pointer, size);
                } catch (Throwable t) {
                    throw CompilerDirectives.shouldNotReachHere(t);
                }
                free(pointer);
                referencesToBeFreed.clear();
            } finally {
                CExtCommonNodes.ReadAndClearNativeException.executeUncached(threadState);
                if (savedException != PNone.NO_VALUE) {
                    CExtCommonNodes.TransformExceptionToNativeNode.executeUncached(savedException);
                }
            }
        }
    }

    /**
     * Releases a native wrapper. This requires to remove the native wrapper from any lookup tables
     * and to free potentially allocated native resources. If native wrappers receive
     * {@code toNative}, either a <it>handle pointer</it> is allocated or some off-heap memory is
     * allocated. This method takes care of that and will also free any off-heap memory.
     */
    @TruffleBoundary
    public static void releaseNativeWrapper(PythonContext context, long nativePointer) {

        // If wrapper already received toNative, release the handle or free the native memory.
        if (nativePointer != PythonObject.UNINITIALIZED) {
            if (LOGGER.isLoggable(Level.FINE)) {
                LOGGER.fine(PythonUtils.formatJString("Freeing native replacement/stub object with pointer: 0x%x", nativePointer));
            }
            if (HandlePointerConverter.pointsToPyHandleSpace(nativePointer)) {
                if (HandlePointerConverter.pointsToPyIntHandle(nativePointer) || HandlePointerConverter.pointsToPyFloatHandle(nativePointer)) {
                    return;
                }
                CApiContext cApiContext = context.getCApiContext();
                if (ImageInfo.inImageRuntimeCode()) {
                    GraalPyVarObject nativeCompanion = GraalPyVarObject.fromTaggedPointer(cApiContext, nativePointer);
                    if (nativeCompanion.isStrongReference()) {
                        assert nativeCompanion.managedObject != null;
                        freeNativeStub(cApiContext, nativePointer, false);
                    }
                } else {
                    int handleTableIndex = readIntField(HandlePointerConverter.pointerToStub(nativePointer), CFields.GraalPyObject__handle_table_index__i);
                    CApiTransitions.nativeStubLookupRemove(context.handleContext, handleTableIndex);
                    // In this case, we are up to free a native object stub.
                    assert tableEntryRemoved(context.handleContext, nativePointer);
                    freeNativeStub(cApiContext, nativePointer, false);
                }
            } else {
                nativeLookupRemove(context.handleContext, nativePointer);
                free(nativePointer);
            }
        }
    }

    private static boolean tableEntryRemoved(HandleContext context, long pointer) {
        assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
        assert !ImageInfo.inImageRuntimeCode();
        int id = readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
        return id <= 0 || nativeStubLookupGet(context, pointer, id) == null;
    }

    /**
     * Iterates through the native lookup table and for all Python object references that were not
     * allocated from Java, it decrefs {@link PythonObject#MANAGED_REFCNT}, and if the refcount is
     * then {@code 0} it eventually calls {@code Py_Dealloc} on those objects. Hence, this method
     * may run user code.
     *
     * @param context
     * @param handleContext
     */
    public static void deallocNativeReplacements(PythonContext context, HandleContext handleContext) {
        assert context.ownsGil();
        assert context.isFinalizing();
        assert !context.getEnv().getContext().isCancelling() : "must not run user code when canceling";

        ArrayList<Long> referencesToBeFreed = new ArrayList<>();
        Iterator<Entry<Long, IdReference<?>>> iterator = handleContext.nativeLookup.entrySet().iterator();
        while (iterator.hasNext()) {
            IdReference<?> ref = iterator.next().getValue();
            if (ref instanceof PythonObjectReference reference) {
                if (!reference.isAllocatedFromJava()) {
                    // This memory must be freed from C
                    if (subNativeRefCount(reference.pointer, MANAGED_REFCNT) == 0) {
                        // Only the managed references exist, we can dealloc
                        referencesToBeFreed.add(reference.pointer);
                        iterator.remove();
                    } else {
                        // There is a native reference which presumably will decref this one at a
                        // later point and call tp_dealloc then
                    }
                }
            }
        }
        releaseNativeObjects(context, referencesToBeFreed);
        pollReferenceQueueIfPending(context);
    }

    public static void freeNativeReplacementStructs(PythonContext context, HandleContext handleContext) {
        assert context.ownsGil();
        handleContext.nativeLookup.forEach((l, ref) -> {
            if (ref instanceof PythonObjectReference reference) {
                // We don't expect references to objects that would have a native object stub.
                assert reference.handleTableIndex == -1;
                /*
                 * We expect at this point that most if not all references left were allocated from
                 * Java and can be freed here. There may be stragglers that are waiting for a GC
                 * though, so we have to check.
                 */
                if (reference.isAllocatedFromJava()) {
                    freeNativeStruct(reference);
                }
            }
        });
        handleContext.nativeLookup.clear();
        Arrays.fill(handleContext.nativeTypeLookup, null);
    }

    public static boolean disableReferenceQueuePolling(HandleContext handleContext) {
        if (handleContext.referenceQueuePollingState == RQ_READY) {
            PythonContext context = PythonContext.get(null);
            if (!handleContext.referenceQueueCoordinator.disable(context.getLanguage().unavailableSafepointLocation)) {
                return true;
            }
            handleContext.referenceQueuePollingState = RQ_DISABLED_TEMP;
            return false;
        }
        return true;
    }

    public static void enableReferenceQueuePolling(HandleContext handleContext) {
        if (handleContext.referenceQueuePollingState == RQ_DISABLED_TEMP) {
            handleContext.referenceQueuePollingState = RQ_READY;
            handleContext.referenceQueueCoordinator.enable();
        }
    }

    public static void initializeReferenceQueuePolling(HandleContext handleContext) {
        assert handleContext.referenceQueuePollingState == RQ_UNINITIALIZED : handleContext.referenceQueuePollingState;
        handleContext.referenceQueuePollingState = RQ_READY;
    }

    public static void disableReferenceQueuePollingPermanently(HandleContext handleContext) {
        handleContext.referenceQueuePollingState = RQ_DISABLED_PERMANENT;
    }

    /**
     * Processes a lock-free handoff from the reference-queue watcher. The watcher removes the
     * first reference and publishes it by replacing {@code WATCHING} in the coordinator's atomic
     * state. A Python thread reads that state once; a {@link Reference} means that work is pending
     * and is passed on as the expected value used to claim exclusive draining ownership. In the
     * watcher steady state, a non-reference value returns immediately without taking a lock or
     * inspecting the queue. If no watcher exists, reference-queue polling falls back to the direct,
     * uncoordinated path.
     */
    public static void pollReferenceQueueIfPending(PythonContext context) {
        HandleContext handleContext = context.handleContext;
        if (!PythonOptions.AUTOMATIC_ASYNC_ACTIONS) {
            pollReferenceQueue(context, null, false);
            return;
        }
        Object state = handleContext.referenceQueueCoordinator.getState();
        if (state instanceof Reference<?> reference) {
            pollReferenceQueue(context, reference, false);
        } else if (state == ReferenceQueueCoordinator.State.INACTIVE) {
            // Preserve polling when the watcher is disabled by configuration.
            pollReferenceQueue(context, null, false);
        }
    }

    private static void freeNativeStub(CApiContext cApiContext, PythonObjectReference ref) {
        assert !ImageInfo.inImageRuntimeCode();
        freeNativeStub(cApiContext, ref.pointer, ref.gc);
    }

    private static void freeNativeStub(CApiContext cApiContext, long pointer, boolean gc) {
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
                free(nonCompactDataPointer);
            }
            long utf8data = GraalPyUnicodeObjectUtil.getUtf8DataPointer(rawPointer);
            if (utf8data != NULLPTR) {
                if (isLoggable) {
                    LOGGER.fine(PythonUtils.formatJString("releasing native utf8 data of GraalPyUnicodeObject stub 0x%x", utf8data));
                }
                free(utf8data);
            }
        }
        if (gc) {
            PyObjectGCDelNode.executeUncached(pointer);
        } else {
            if (isLoggable) {
                LOGGER.fine(PythonUtils.formatJString("releasing native object stub 0x%x", rawPointer));
            }
            if (ImageInfo.inImageRuntimeCode()) {
                GraalPyVarObject graalPyVarObject = GraalPyVarObject.fromTaggedPointer(cApiContext, pointer);
                assert graalPyVarObject.isStrongReference();
                CApiTransitions.keepAliveListRemove(cApiContext.getContext().handleContext, graalPyVarObject);
                graalPyVarObject.managedObject = null;
            } else {
                free(rawPointer);
            }
        }
    }

    /**
     * Free a native structure that was allocated from Java and is tied to the lifetime of a Java
     * object. This method will be called during context finalization and must not run user code.
     */
    private static void freeNativeStruct(PythonObjectReference ref) {
        assert ref.handleTableIndex == -1;
        assert ref.isAllocatedFromJava();
        assert !ref.gc;
        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(PythonUtils.formatJString("releasing %s", ref));
        }
        free(ref.pointer);
    }

    private static void freeNativeStorage(NativeStorageReference ref) {
        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(PythonUtils.formatJString("releasing %s", ref));
        }
        free(ref.ptr);
    }

    /**
     * Releases native object stubs retained by the handle table or the pinned companion keep-alive
     * list. This method clears the corresponding roots but runs no guest code.
     */
    public static void freeNativeObjectStubs(PythonContext context) {
        CompilerAsserts.neverPartOfCompilation();
        // TODO(fa): this should not require the GIL (GR-51314)
        assert context.ownsGil();
        assert context.isFinalizing();
        HandleContext handleContext = context.handleContext;

        if (ImageInfo.inImageRuntimeCode()) {
            GraalPyVarObject head = handleContext.keepAliveListHead;
            while (head.next != head) {
                GraalPyVarObject nativeCompanion = head.next;
                // Unlink the native GC entry before releasing the Java root. The referent may
                // already be weak or collected, so derive the pointer from the companion itself.
                if (nativeCompanion.gcNext != 0) {
                    GCListRemoveNode.executeOpUncached(nativeCompanion.graalPyVarObjectToTaggedPointer(context.getCApiContext()));
                }
                keepAliveListRemove(handleContext, nativeCompanion);
                nativeCompanion.managedObject = null;
            }
            return;
        }

        for (int i = HandleContext.FIRST_VALID_INDEX; i < handleContext.nativeStubLookup.length; i++) {
            CApiNativeStub ref = handleContext.nativeStubLookup[i];
            // not all slots of the handle table are currently used
            if (ref == null) {
                continue;
            }

            assert ref instanceof PythonObject || ref instanceof PythonObjectReference || CApiContext.isSpecialSingleton(ref);

            nativeStubLookupRemove(handleContext, i);
            if (ref instanceof PythonObjectReference pythonObjectReference) {
                freeNativeStub(context.getCApiContext(), pythonObjectReference);
            } else if (ref instanceof PythonObject pythonObject) {
                long pointer = pythonObject.getNativePointer();
                pythonObject.clearNativePointer();
                Object type = GetClassNode.executeUncached(pythonObject);
                boolean isGc = (GetTypeFlagsNode.executeUncached(type) & TypeFlags.HAVE_GC) != 0;
                // all pointers in 'nativeStubLookup' need to be tagged pointers
                assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
                freeNativeStub(context.getCApiContext(), pointer, isGc);
            }
            // The remaining type of objects are special singletons which are free'd separately.
        }
    }

    /**
     * Frees any native storage registered in {@link HandleContext#nativeStorageReferences}. This
     * doesn't decref the contained objects because that could run arbitrary guest code which is not
     * allowed here.
     */
    public static void freeNativeStorages(HandleContext handleContext) {
        // TODO(fa): this should not require the GIL (GR-51314)
        assert PythonContext.get(null).ownsGil();
        assert PythonContext.get(null).isFinalizing();
        handleContext.nativeStorageReferences.forEach(CApiTransitions::freeNativeStorage);
        handleContext.nativeStorageReferences.clear();
    }

    /**
     * We need to call __dealloc__ for native weakref objects before exit, as some objects might
     * need to use capi functions.
     */
    @TruffleBoundary
    public static void addNativeWeakRef(PythonContext pythonContext, PythonAbstractNativeObject object) {
        pythonContext.handleContext.nativeWeakRef.put(getNativePointer(object), 0L);
    }

    /**
     * In case a weakref object is being collected. We must remove it from the list to avoid double
     * deallocation at exit.
     */
    @TruffleBoundary
    public static void removeNativeWeakRef(PythonContext pythonContext, long pointer) {
        pythonContext.handleContext.nativeWeakRef.remove(pointer);
    }

    public static long getNativePointer(Object obj) {
        if (obj instanceof PythonAbstractNativeObject object) {
            return object.ref.pointer;
        } else {
            return 0;
        }
    }

    /**
     * Deallocates any native weak reference that is still reachable via
     * {@link HandleContext#nativeWeakRef}. This method then clears the table and will call
     * {@link NativeCAPISymbol#FUN_SHUTDOWN_BULK_DEALLOC} which may run arbitrary guest code.
     */
    public static void deallocateNativeWeakRefs(PythonContext pythonContext) {
        CompilerAsserts.neverPartOfCompilation();
        assert pythonContext.ownsGil();
        HandleContext context = pythonContext.handleContext;
        int idx = -1;
        Long[] list = context.nativeWeakRef.keySet().toArray(new Long[0]);
        context.nativeWeakRef.clear();
        long[] ptrArray = new long[list.length];
        for (Long ptr : list) {
            if (ptr != NULLPTR) {
                IdReference<?> ref = nativeLookupGet(context, ptr);
                Object object = ref != null ? ref.get() : null;
                long refCount = ref != null ? readNativeRefCount(ptr) : 0;
                /*
                 * Only deallocate weakref referents whose managed wrapper has already been
                 * collected and that have no additional native owners. Forcing deallocation while
                 * native owners remain can leave dangling references for later shutdown DECREFs.
                 */
                if (object == null && refCount == MANAGED_REFCNT) {
                    nativeLookupRemove(context, ptr);
                    ptrArray[++idx] = ptr;
                }
            }
        }
        if (idx != -1) {
            int len = idx + 1;
            long array = mallocPtrArray(len);
            try {
                writePtrArrayElements(array, 0, ptrArray, 0, len);
                try {
                    ExternalFunctionInvoker.invokeSHUTDOWN_BULK_DEALLOC(
                                    CApiContext.getNativeSymbol(null, NativeCAPISymbol.FUN_SHUTDOWN_BULK_DEALLOC).getAddress(), array, len);
                } catch (Throwable t) {
                    throw CompilerDirectives.shouldNotReachHere(t);
                }
            } finally {
                free(array);
                context.nativeWeakRef.clear();
            }
        }
        // we are holding the GIL; no one can create weakrefs concurrently
        assert context.nativeWeakRef.isEmpty();
    }

    public static void maybeGCALot(Node inliningTarget) {
        if (GCALot != 0) {
            maybeGC(PythonContext.get(inliningTarget));
        }
    }

    @TruffleBoundary
    private static void maybeGC(PythonContext context) {
        GCALotTotalCounter++;
        if (GCALotTotalCounter < GCALotWait) {
            // skip
        } else if (++GCALotCounter >= GCALot) {
            LOGGER.info("GC A Lot - calling System.gc (opportunities=" + GCALotTotalCounter + ")");
            GCALotCounter = 0;
            PythonUtils.forceFullGC();
            pollReferenceQueueIfPending(context);
        }
    }

    @TruffleBoundary
    public static Object lookupNative(long pointer) {
        log(pointer);
        IdReference<?> reference = nativeLookupGet(getContext(), pointer);
        if (reference != null) {
            return logResultBoundary(reference.get());
        }
        return logResult(null);
    }

    @TruffleBoundary
    public static IdReference<?> nativeLookupGet(HandleContext context, long pointer) {
        return context.nativeLookup.get(pointer);
    }

    @TruffleBoundary
    public static void nativeLookupPut(HandleContext context, long pointer, NativeObjectReference value) {
        assert !HandlePointerConverter.pointsToPyHandleSpace(pointer);
        assert !PythonOptions.detailedAssertionsEnabled() || !context.nativeLookup.containsKey(pointer) || context.nativeLookup.get(pointer).get() == null;
        IdReference<?> previous = context.nativeLookup.put(pointer, value);
        if (previous instanceof NativeObjectReference) {
            /*
             * The old wrapper can be cleared before its queue entry is drained, especially while
             * the native collector disables polling. The new wrapper already added its managed
             * reference, so retire the old contribution now. Its eventual queue entry must neither
             * remove the replacement nor subtract this contribution a second time.
             */
            long refCount = subNativeRefCount(pointer, MANAGED_REFCNT);
            assert refCount >= MANAGED_REFCNT;
        }
    }

    @TruffleBoundary
    public static void nativeLookupPut(HandleContext context, long pointer, PythonObjectReference value) {
        assert !HandlePointerConverter.pointsToPyHandleSpace(pointer);
        assert !PythonOptions.detailedAssertionsEnabled() || !context.nativeLookup.containsKey(pointer) || context.nativeLookup.get(pointer).get() == null;
        context.nativeLookup.put(pointer, value);
    }

    @TruffleBoundary
    public static IdReference<?> nativeLookupRemove(HandleContext context, long pointer) {
        return context.nativeLookup.remove(pointer);
    }

    @TruffleBoundary
    private static boolean nativeLookupRemove(HandleContext context, long pointer, IdReference<?> expected) {
        return context.nativeLookup.remove(pointer, expected);
    }

    public static IdReference<?> nativeTypeLookupGet(HandleContext context, long pointer, int idx) {
        assert idx != 0;
        assert !HandlePointerConverter.pointsToPyHandleSpace(pointer);
        IdReference<?> result = context.nativeTypeLookup[idx];
        assert !PythonOptions.detailedAssertionsEnabled() || result == nativeLookupGet(context, pointer);
        return result;
    }

    @TruffleBoundary
    private static int nativeTypeLookupPut(HandleContext context, IdReference<?> value, long pointer) throws OverflowException {
        assert !HandlePointerConverter.pointsToPyHandleSpace(pointer);
        for (int i = 0; i < context.nativeTypeLookup.length; i++) {
            if (context.nativeTypeLookup[i] == null) {
                context.nativeTypeLookup[i] = value;
                return i;
            }
        }
        // table is full; resize it
        int oldSize = context.nativeTypeLookup.length;
        /*
         * Creating types is an expensive operation and types are usually created once and stay
         * alive for a long time (if not immortal). We therefore always grow linearly.
         */
        int newSize = PythonUtils.addExact(oldSize, 64);
        assert newSize != oldSize;
        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(String.format("Resizing native type lookup table: %d -> %d", oldSize, newSize));
        }
        context.nativeTypeLookup = Arrays.copyOf(context.nativeTypeLookup, newSize);
        assert context.nativeTypeLookup[oldSize] == null;
        context.nativeTypeLookup[oldSize] = value;
        return oldSize;
    }

    @TruffleBoundary
    private static void nativeTypeLookupUpdate(HandleContext context, int typeLookupIdx, IdReference<?> value) {
        assert 0 < typeLookupIdx && typeLookupIdx < context.nativeTypeLookup.length;
        assert context.nativeTypeLookup[typeLookupIdx] != null;
        assert context.nativeTypeLookup[typeLookupIdx].get() == null;
        context.nativeTypeLookup[typeLookupIdx] = value;
    }

    public static void nativeTypeLookupRemove(HandleContext context, long ptr, int typeLookupIdx) {
        CompilerAsserts.neverPartOfCompilation();
        assert 0 < typeLookupIdx && typeLookupIdx < context.nativeTypeLookup.length;
        assert context.nativeTypeLookup[typeLookupIdx] != null;
        assert isValidTypeLookupEntry(context.nativeTypeLookup[typeLookupIdx].get(), ptr);
        context.nativeTypeLookup[typeLookupIdx] = null;
    }

    private static boolean isValidTypeLookupEntry(Object entry, long ptr) {
        return entry == null ||
                        entry instanceof PythonManagedClass managedClass && managedClass.getNativePointer() == ptr ||
                        entry instanceof PythonNativeClass nativeClass && nativeClass.getPtr() == ptr;
    }

    public static CApiNativeStub nativeStubLookupGet(HandleContext context, long pointer, int idx) {
        assert !ImageInfo.inImageRuntimeCode() : "handle table is not used on Native Image";
        if (idx <= 0) {
            if (PythonContext.DEBUG_CAPI && HandleContext.getShadowTable(context.nativeStubLookupShadowTable, pointer) != null) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            return null;
        }
        CApiNativeStub result = context.nativeStubLookup[idx];
        if (PythonContext.DEBUG_CAPI && HandleContext.getShadowTable(context.nativeStubLookupShadowTable, pointer) != result) {
            throw CompilerDirectives.shouldNotReachHere();
        }
        return result;
    }

    /**
     * Reserves a free slot in the handle table that can later be used to store a
     * {@link PythonObjectReference} using {@link #nativeStubLookupPut}. If the handle table is
     * currently too small, it will be enlarged.
     *
     * @throws OverflowException Indicates that we cannot resize the handle table anymore. This
     *             essentially indicates a Python-level MemoryError.
     */
    private static int nativeStubLookupReserve(HandleContext context) throws OverflowException {
        int idx = context.nativeStubLookupFreeStack.pop();
        if (idx == -1) {
            idx = resizeNativeStubLookupTable(context);
        }
        assert context.nativeStubLookup[idx] == null;
        return idx;
    }

    @TruffleBoundary
    private static int resizeNativeStubLookupTable(HandleContext context) throws OverflowException {
        int oldSize = context.nativeStubLookup.length;
        // exponentially grow until 1 MB; then linearly grow by 1 MB
        int newSize;
        if (oldSize < HandleContext.DEFAULT_CAPACITY) {
            newSize = HandleContext.DEFAULT_CAPACITY;
        } else {
            newSize = oldSize >= HandleContext.LINEAR_THRESHOLD ? PythonUtils.addExact(oldSize, HandleContext.LINEAR_THRESHOLD) : PythonUtils.multiplyExact(oldSize, 2);
        }
        assert newSize != oldSize;
        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(String.format("Resizing native stub lookup table: %d -> %d", oldSize, newSize));
        }
        context.nativeStubLookup = Arrays.copyOf(context.nativeStubLookup, newSize);
        context.nativeStubLookupFreeStack.pushRange(Math.max(oldSize, HandleContext.FIRST_VALID_INDEX), newSize);
        return context.nativeStubLookupFreeStack.pop();
    }

    private static int nativeStubLookupPut(HandleContext context, int idx, CApiNativeStub value, long pointer) {
        assert !ImageInfo.inImageRuntimeCode() : "handle table is not used on Native Image";
        assert idx > 0;
        assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
        assert value instanceof PythonObject || value instanceof PythonObjectReference || CApiContext.isSpecialSingleton(value);
        assert context.nativeStubLookup[idx] == null || context.nativeStubLookup[idx] == value;
        context.nativeStubLookup[idx] = value;
        if (PythonContext.DEBUG_CAPI) {
            CApiNativeStub prev = HandleContext.putShadowTable(context.nativeStubLookupShadowTable, pointer, value);
            if (prev != null && prev != value) {
                throw CompilerDirectives.shouldNotReachHere();
            }
        }
        return idx;
    }

    public static void keepAliveListPut(HandleContext context, GraalPyVarObject value) {
        assert ImageInfo.inImageRuntimeCode() : "keep alive list is only used on Native Image";
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Putting GraalPyVarObject 0x%x into keep-alive list",
                            value.graalPyVarObjectToTaggedPointer(PythonContext.get(null).getCApiContext())));
        }
        assert context.keepAliveListHead != null;
        GraalPyVarObject tail = context.keepAliveListHead.prev;
        assert tail.next == context.keepAliveListHead;
        value.next = tail.next;
        tail.next = value;
        value.prev = tail;
        context.keepAliveListHead.prev = value;
    }

    private static void keepAliveListRemove(HandleContext context, GraalPyVarObject value) {
        assert ImageInfo.inImageRuntimeCode() : "keep alive list is only used on Native Image";
        assert PInt.isIntRange(value.handleTableIndex);

        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Removing GraalPyVarObject 0x%x from keep-alive list",
                            value.graalPyVarObjectToTaggedPointer(PythonContext.get(null).getCApiContext())));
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

    private static void nativeStubLookupReplaceByWeak(HandleContext context, int idx, PythonObjectReference value, long pointer) {
        assert !ImageInfo.inImageRuntimeCode() : "handle table is not used on Native Image";
        assert idx > 0;
        assert idx == value.handleTableIndex;
        assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
        assert context.nativeStubLookup[idx] == value.get();
        context.nativeStubLookup[idx] = value;
        if (PythonContext.DEBUG_CAPI) {
            CApiNativeStub prev = HandleContext.putShadowTable(context.nativeStubLookupShadowTable, pointer, value);
            if (prev != value.get()) {
                throw CompilerDirectives.shouldNotReachHere();
            }
        }
    }

    public static void nativeStubLookupRemove(HandleContext context, PythonObjectReference ref) {
        assert HandlePointerConverter.pointsToPyHandleSpace(ref.pointer);
        nativeStubLookupRemove(context, ref.handleTableIndex);
    }

    public static CApiNativeStub nativeStubLookupRemove(HandleContext context, int idx) {
        if (ImageInfo.inImageRuntimeCode()) {
            throw CompilerDirectives.shouldNotReachHere();
        }
        assert idx >= HandleContext.FIRST_VALID_INDEX;
        CApiNativeStub result = context.nativeStubLookup[idx];
        assert result instanceof PythonObjectReference || result instanceof PythonObject || CApiContext.isSpecialSingleton(result);
        context.nativeStubLookup[idx] = null;
        context.nativeStubLookupFreeStack.push(idx);
        if (PythonContext.DEBUG_CAPI && HandleContext.removeShadowTable(context.nativeStubLookupShadowTable, result) != result) {
            throw CompilerDirectives.shouldNotReachHere();
        }
        return result;
    }

    public static final class HandlePointerConverter {

        // Aligned with handles.h in our C API. Update comment there if you change or move these.
        private static final long HANDLE_TAG_BIT = 1L << 63;
        private static final long INTEGER_TAG_BIT = 1L << 62;
        private static final long FLOAT_TAG_BIT = 1L << 61;

        /**
         * Some libraries (notably cffi) do pointer tagging and therefore assume aligned pointers
         * (aligned to 8 bytes). This means, the three LSBs need to be 0.
         */
        private static final int POINTER_ALIGNMENT_SHIFT = 3;
        private static final long POINTER_ALIGNMENT_MASK = (1L << POINTER_ALIGNMENT_SHIFT) - 1L;
        private static final long _35BIT_MASK = 0xFFFFFFFFL << 3;

        public static boolean pointsToPyHandleSpace(long pointer) {
            return (pointer & HANDLE_TAG_BIT) != 0;
        }

        public static boolean pointsToPyIntHandle(long pointer) {
            return (pointer & INTEGER_TAG_BIT) != 0;
        }

        public static boolean pointsToPyFloatHandle(long pointer) {
            return (pointer & FLOAT_TAG_BIT) != 0;
        }

        public static long stubToPointer(long stubPointer) {
            assert (stubPointer & POINTER_ALIGNMENT_MASK) == 0;
            return stubPointer | HANDLE_TAG_BIT;
        }

        public static long intToPointer(int value) {
            return ((long) value << 3) & _35BIT_MASK | HANDLE_TAG_BIT | INTEGER_TAG_BIT;
        }

        public static long floatToPointer(float value) {
            long rawFloatBits = Float.floatToRawIntBits(value);
            return (rawFloatBits << 3) & _35BIT_MASK | HANDLE_TAG_BIT | FLOAT_TAG_BIT;
        }

        public static long pointerToStub(long pointer) {
            assert (pointer & ~HANDLE_TAG_BIT & POINTER_ALIGNMENT_MASK) == 0;
            return pointer & ~HANDLE_TAG_BIT;
        }

        public static long pointerToLong(long pointer) {
            assert !PythonOptions.detailedAssertionsEnabled() || Integer.toHexString((int) ((pointer & ~(HANDLE_TAG_BIT | INTEGER_TAG_BIT)) >> 3)).equals(Long.toHexString(((pointer &
                            ~(HANDLE_TAG_BIT | INTEGER_TAG_BIT)) >> 3)));
            return (int) (pointer >> 3);
        }

        public static double pointerToDouble(long pointer) {
            assert !PythonOptions.detailedAssertionsEnabled() || Integer.toHexString((int) ((pointer & ~(HANDLE_TAG_BIT | FLOAT_TAG_BIT)) >> 3)).equals(Long.toHexString(((pointer & ~(HANDLE_TAG_BIT |
                            FLOAT_TAG_BIT)) >> 3)));
            return Float.intBitsToFloat((int) (pointer >> 3));
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({CApiContext.class, PGuards.class})
    public abstract static class FirstToNativeNode extends Node {

        public static long executeUncached(PythonAbstractObject object, long initialRefCount) {
            return FirstToNativeNodeGen.getUncached().execute(null, object, initialRefCount);
        }

        public abstract long execute(Node inliningTarget, PythonAbstractObject object, long initialRefCount);

        @Specialization
        @TruffleBoundary
        static long doPythonManagedClass(@SuppressWarnings("unused") Node inliningTarget, PythonManagedClass clazz, @SuppressWarnings("unused") long initialRefCount) {
            assert !clazz.isNative();
            /*
             * Note: it's important that we first allocate the empty 'PyTypeStruct' and register it
             * to the wrapper before we do the type's initialization. Otherwise, we will run into an
             * infinite recursion because, e.g., some type uses 'None', so the 'NoneType' will be
             * transformed to native but 'NoneType' may have some field that is initialized with
             * 'None' and so on.
             *
             * If we first set the empty struct and initialize it afterward, everything is fine.
             */
            boolean heaptype = (GetTypeFlagsNode.executeUncached(clazz) & TypeFlags.HEAPTYPE) != 0;
            long size = CStructs.PyTypeObject.size();
            if (heaptype) {
                size = CStructs.PyHeapTypeObject.size();
                Object metatype = GetClassNode.executeUncached(clazz);
                size = Math.max(size, TypeNodes.GetBasicSizeNode.executeUncached(metatype));
            }
            /*
             * For built-in classes, we can always create a strong reference. Those classes are
             * always reachable and a weak reference is not necessary. We will release the native
             * memory in the C API finalization.
             */
            boolean isBuiltinClass = clazz instanceof PythonBuiltinClass;

            long ptr = NativeMemory.calloc(size);
            int typeReference = CApiTransitions.createPythonManagedClassReference(clazz, ptr, true);
            ToNativeTypeNode.initializeType(clazz, ptr, heaptype, typeReference);
            assert !isBuiltinClass || clazz.getRefCount() == IMMORTAL_REFCNT;
            return ptr;
        }

        @Specialization(guards = "isSpecialSingleton(singletonObject)")
        @TruffleBoundary
        static long doSpecialSingleton(@SuppressWarnings("unused") Node inliningTarget, PythonAbstractObject singletonObject, long initialRefCount) {
            assert initialRefCount == IMMORTAL_REFCNT;
            assert !PythonToNativeInternalNode.mapsToNull(singletonObject);

            Object type = GetClassNode.executeUncached(singletonObject);
            assert (GetTypeFlagsNode.executeUncached(type) & TypeFlags.HAVE_GC) == 0;

            if (ImageInfo.inImageRuntimeCode()) {
                PythonContext context = PythonContext.get(null);
                long obType = PythonToNativeInternalNode.executeUncached(EnsurePythonObjectNode.executeUncached(context, type), true);
                GraalPyVarObject graalPyVarObject = GraalPyVarObject.createPyObject(initialRefCount, obType);
                graalPyVarObject.setSpecialSingleton(singletonObject);
                long pointer = graalPyVarObject.graalPyVarObjectToTaggedPointer(context.getCApiContext());
                if (LOGGER.isLoggable(Level.FINER)) {
                    LOGGER.finer(PythonUtils.formatJString("Creating GraalPyVarObject 0x%x for special singleton %s", pointer, singletonObject));
                }
                /*
                 * If we need a strong ref, we need to explicitly keep the native companion object
                 * alive in a global list. This is because the companion will be collected (even if
                 * pinned) when there are no more references from Java. However, C exts could still
                 * use the pointer.
                 */
                CApiTransitions.keepAliveListPut(context.handleContext, graalPyVarObject);
                assert graalPyVarObject.isStrongReference();
                return pointer;
            }
            return AllocateNativeObjectStubNodeGen.getUncached().execute(inliningTarget, singletonObject, type, CStructs.GraalPyObject, IMMORTAL_REFCNT, false, 0);
        }

        @Specialization(guards = "!isManagedClass(pythonObject)")
        static long doOther(Node inliningTarget, PythonObject pythonObject, long initialRefCount,
                        @Exclusive @Cached InlinedConditionProfile isVarObjectProfile,
                        @Exclusive @Cached InlinedConditionProfile isGcProfile,
                        @Exclusive @Cached InlinedConditionProfile isFloatObjectProfile,
                        @Exclusive @Cached InlinedConditionProfile isStringObjectProfile,
                        @Cached GetPythonObjectClassNode getClassNode,
                        @Cached(inline = false) GetTypeFlagsNode getTypeFlagsNode,
                        @Cached TruffleString.CodePointLengthNode codePointLengthNode,
                        @Cached PyObjectGCTrackNode gcTrackNode,
                        @Cached AllocateNativeObjectStubNode allocateNativeObjectStubNode,
                        @Cached PythonToNativeNewRefNode toNative) {

            // for types, we always need to allocate the full PyTypeObject
            assert !(pythonObject instanceof PythonManagedClass);
            assert !CApiContext.isSpecialSingleton(pythonObject);

            Object type = getClassNode.execute(inliningTarget, pythonObject);
            boolean gc = isGcProfile.profile(inliningTarget, (getTypeFlagsNode.execute(type) & TypeFlags.HAVE_GC) != 0);
            if (ImageInfo.inImageRuntimeCode()) {
                PythonContext pythonContext = PythonContext.get(inliningTarget);
                long obType = toNative.execute(type);
                GraalPyVarObject graalPyVarObject;
                if (isVarObjectProfile.profile(inliningTarget, pythonObject instanceof PTuple)) {
                    SequenceStorage sequenceStorage = ((PTuple) pythonObject).getSequenceStorage();
                    long obItemPtr = NULLPTR;
                    if (sequenceStorage instanceof NativeSequenceStorage nativeSequenceStorage) {
                        obItemPtr = nativeSequenceStorage.getPtr();
                    }
                    graalPyVarObject = GraalPyVarObject.createPyVarObject(initialRefCount, obType, sequenceStorage.length(), obItemPtr);
                } else if (isFloatObjectProfile.profile(inliningTarget, pythonObject instanceof PFloat)) {
                    double fval = ((PFloat) pythonObject).getValue();
                    graalPyVarObject = GraalPyVarObject.createPyFloatObject(initialRefCount, obType, fval);
                } else if (isStringObjectProfile.profile(inliningTarget, pythonObject instanceof PString)) {
                    PString stringObject = (PString) pythonObject;
                    if (!stringObject.isMaterialized()) {
                        throw CompilerDirectives.shouldNotReachHere("unmaterialized PString should already have a native unicode stub");
                    }
                    TruffleString.Encoding unicodeEncoding;
                    int unicodeCharSize;
                    boolean isAscii = false;
                    long unicodeByteLength;
                    TruffleString unicodeString = stringObject.getMaterialized();
                    TruffleString.CodeRange range = getCodeRangeNode.execute(unicodeString, PythonUtils.TS_ENCODING);
                    if (range == TruffleString.CodeRange.ASCII) {
                        isAscii = true;
                        unicodeCharSize = 1;
                        unicodeEncoding = TruffleString.Encoding.US_ASCII;
                    } else if (range.isSubsetOf(TruffleString.CodeRange.LATIN_1)) {
                        unicodeCharSize = 1;
                        unicodeEncoding = TruffleString.Encoding.ISO_8859_1;
                    } else if (range.isSubsetOf(TruffleString.CodeRange.BMP)) {
                        unicodeCharSize = 2;
                        unicodeEncoding = TruffleString.Encoding.UTF_16;
                    } else {
                        unicodeCharSize = 4;
                        unicodeEncoding = TruffleString.Encoding.UTF_32;
                    }
                    unicodeString = switchEncodingNode.execute(unicodeString, unicodeEncoding);
                    unicodeByteLength = unicodeString.byteLength(unicodeEncoding);
                    graalPyVarObject = GraalPyVarObject.createPyUnicodeObject(initialRefCount, obType, unicodeByteLength / unicodeCharSize, unicodeByteLength, unicodeCharSize,
                                    createGraalPyUnicodeObjectState(unicodeCharSize, isAscii, GRAALPY_UNICODE_INTERN_STATE_UNDETERMINED));
                    registerNativeStorage(pythonContext, graalPyVarObject, graalPyVarObject.data, (int) graalPyVarObject.obItem);
                    writeTruffleStringNode.write(graalPyVarObject.data, unicodeString, unicodeEncoding);
                } else {
                    graalPyVarObject = GraalPyVarObject.createPyObject(initialRefCount, obType);
                }
                graalPyVarObject.setManagedObject(pythonObject);

                CApiContext cApiContext = pythonContext.getCApiContext();
                long pointer = graalPyVarObject.graalPyVarObjectToTaggedPointer(cApiContext);
                if (LOGGER.isLoggable(Level.FINER)) {
                    LOGGER.finer(PythonUtils.formatJString("Creating GraalPyVarObject 0x%x for object %s", pointer, pythonObject));
                }
                if (initialRefCount > MANAGED_REFCNT) {
                    /*
                     * If we need a strong ref, we need to explicitly keep the native companion
                     * object alive in a global list. This is because the companion will be
                     * collected (even if pinned) when there are no more references from Java.
                     * However, C exts could still use the pointer.
                     */
                    HandleContext handleContext = pythonContext.handleContext;
                    CApiTransitions.keepAliveListPut(handleContext, graalPyVarObject);
                    assert graalPyVarObject.isStrongReference();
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

        public static long getInitialRefcnt(boolean newRef, boolean immortal) {
            if (immortal) {
                return IMMORTAL_REFCNT;
            }
            return MANAGED_REFCNT + (newRef ? 1 : 0);
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class AllocateNativeObjectStubNode extends Node {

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

            // this path should not be reached on Native Image
            if (ImageInfo.inImageRuntimeCode()) {
                throw CompilerDirectives.shouldNotReachHere();
            }

            log(object);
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
                if (initialRefCount > MANAGED_REFCNT) {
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
            return logResult(taggedPointer);
        }
    }

    /**
     * Creates a {@link PythonObjectReference} to {@code delegate} and connects that to the given
     * native {@code pointer} such that the {@code pointer} can be resolved to the {@code delegate}.
     */
    @TruffleBoundary
    @SuppressWarnings("try")
    public static void createReference(PythonContext pythonContext, PythonObject obj, long ptr) {
        try (GilNode.UncachedAcquire ignored = GilNode.uncachedAcquire()) {
            /*
             * The first test if '!obj.isNative()' in the caller is done on a fast-path but not
             * synchronized. So, repeat the test after the GIL was acquired.
             */
            if (!obj.isNative()) {
                logVoid(obj, ptr);
                obj.setNativePointer(ptr);
                pollReferenceQueueIfPending(pythonContext);
                HandleContext context = pythonContext.handleContext;
                nativeLookupPut(context, ptr, PythonObjectReference.createReplacement(context, obj, ptr, false));
            }
        }
    }

    /**
     * Creates a {@link PythonObjectReference} to the given managed class and connects that to the
     * given native {@code pointer} such that the {@code pointer} can be resolved to the
     * {@code delegate}. This should be used for types because it will set up a fast path for
     * resolving the type's pointer. This fast path can be used if it is known that the pointer is a
     * {@code PyTypeObject *}.
     */
    public static int createPythonManagedClassReference(PythonManagedClass clazz, long ptr, boolean allocatedFromJava) {
        CompilerAsserts.neverPartOfCompilation();
        assert PythonContext.get(null).ownsGil();
        assert !clazz.isNative();

        logVoid(clazz, ptr);
        clazz.setNativePointer(ptr);
        HandleContext context = getContext();
        PythonObjectReference pythonObjectReference = PythonObjectReference.createReplacement(context, clazz, ptr, allocatedFromJava);
        nativeLookupPut(context, ptr, pythonObjectReference);
        try {
            return nativeTypeLookupPut(context, pythonObjectReference, ptr);
        } catch (OverflowException e) {
            // ignore; it's an optimization
            return 0;
        }
    }

    /**
     * Creates a {@link PythonObjectReference} to the given managed class and connects that to the
     * given native {@code pointer} such that the {@code pointer} can be resolved to the
     * {@code delegate}. This should be used for types because it will set up a fast path for
     * resolving the type's pointer. This fast path can be used if it is known that the pointer is a
     * {@code PyTypeObject *}.
     */
    public static int createPythonNativeClassReference(PythonNativeClass clazz) {
        CompilerAsserts.neverPartOfCompilation();
        assert PythonContext.get(null).ownsGil();

        logVoid("Creating fast type lookup for native class ", clazz);
        HandleContext context = getContext();

        try {
            PythonAbstractNativeObject nativeObject = (PythonAbstractNativeObject) clazz;
            return nativeTypeLookupPut(context, nativeObject.ref, clazz.getPtr());
        } catch (OverflowException e) {
            // ignore; it's an optimization
            return 0;
        }
    }

    // logging

    private static void log(Object... args) {
        if (LOGGER.isLoggable(Level.FINER)) {
            logBoundary(args);
        }
    }

    @TruffleBoundary
    private static void logBoundary(Object... args) {
        if (LOGGER.isLoggable(Level.FINER)) {
            CompilerAsserts.neverPartOfCompilation();
            StackTraceElement element = new RuntimeException().getStackTrace()[1];
            StringBuilder str = new StringBuilder();
            String className = element.getClassName();
            if (className.contains(".")) {
                className = className.substring(className.lastIndexOf('.') + 1);
            }
            str.append(className).append(".").append(element.getMethodName()).append(": ");
            for (int i = 0; i < args.length; i++) {
                Object a = args[i];
                str.append(i == 0 ? "" : ", ");
                format(str, a);
            }
            LOGGER.finer(str.toString());
        }
    }

    private static void logVoid(Object... args) {
        log(args);
    }

    private static void format(StringBuilder str, Object a) {
        if (a instanceof Long) {
            str.append(String.format("0x%x", (long) a));
        } else if (a instanceof Integer) {
            str.append(String.format("0x%x", (int) a));
        } else {
            str.append(a);
        }
    }

    @TruffleBoundary
    private static <T> T logResultBoundary(T value) {
        if (LOGGER.isLoggable(Level.FINEST)) {
            CompilerAsserts.neverPartOfCompilation();
            StackTraceElement element = new RuntimeException().getStackTrace()[1];
            StringBuilder str = new StringBuilder("    ==> <").append(element.getLineNumber()).append("> ");
            format(str, value);
            LOGGER.finest(str.toString());
        }
        return value;
    }

    private static <T> T logResult(T value) {
        if (LOGGER.isLoggable(Level.FINEST)) {
            logResultBoundary(value);
        }
        return value;
    }

    @GenerateUncached
    @GenerateInline(false)
    public abstract static class CharPtrToPythonNode extends CExtToJavaNode {

        @TruffleBoundary
        public static Object executeUncached(long pointer) {
            return CApiTransitionsFactory.CharPtrToPythonNodeGen.getUncached().execute(pointer);
        }

        @Specialization
        static Object doGeneric(long pointer,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile nullProfile,
                        @Cached FromCharPointerNode fromCharPointerNode) {
            assert !HandlePointerConverter.pointsToPyHandleSpace(pointer);
            if (nullProfile.profile(inliningTarget, pointer == NULLPTR)) {
                // this specialization is not a shortcut; it actually returns a different object
                return PNone.NO_VALUE;
            }
            log(pointer);
            return logResult(fromCharPointerNode.execute(inliningTarget, pointer));
        }

        @NeverDefault
        public static CharPtrToPythonNode create() {
            return CApiTransitionsFactory.CharPtrToPythonNodeGen.create();
        }

        public static CharPtrToPythonNode getUncached() {
            return CApiTransitionsFactory.CharPtrToPythonNodeGen.getUncached();
        }
    }

    /**
     * Converts a zero-terminated UTF-8 string like {@code PyUnicode_FromString}. Unlike
     * {@link CharPtrToPythonNode}, malformed UTF-8 raises {@code UnicodeDecodeError}.
     */
    @GenerateUncached
    @GenerateInline(false)
    public abstract static class CharPtrToPythonStrictNode extends CExtToJavaNode {

        @TruffleBoundary
        public static Object executeUncached(long pointer) {
            return CApiTransitionsFactory.CharPtrToPythonStrictNodeGen.getUncached().execute(pointer);
        }

        @Specialization
        static Object doGeneric(long pointer,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile nullProfile,
                        @Cached TruffleString.FromZeroTerminatedNativePointerNode fromNativePointerNode,
                        @Cached TruffleString.IsValidNode isValidNode,
                        @Cached TruffleString.SwitchEncodingNode switchEncodingNode) {
            assert !HandlePointerConverter.pointsToPyHandleSpace(pointer);
            if (nullProfile.profile(inliningTarget, pointer == NULLPTR)) {
                return PNone.NO_VALUE;
            }
            TruffleString utf8 = fromNativePointerNode.execute8Bit(pointer, 0, TruffleString.Encoding.UTF_8, true);
            if (!isValidNode.execute(utf8, TruffleString.Encoding.UTF_8)) {
                return doErrorPath(utf8);
            }
            return switchEncodingNode.execute(utf8, PythonUtils.TS_ENCODING);
        }

        @TruffleBoundary
        private static Object doErrorPath(TruffleString utf8) {
            Object input = PFactory.createBytes(PythonLanguage.get(null), utf8.copyToByteArrayUncached(TruffleString.Encoding.UTF_8));
            // This should throw an exception, but we defensively try to return the result just in case the two algorithms are not consistent
            return CodecsModuleBuiltins.CodecsDecodeNode.decodeSlowPath(input, T_UTF8, T_STRICT, true, CharsetMapping.getJavaCharset("UTF-8"), input)[0];
        }

        @NeverDefault
        public static CharPtrToPythonStrictNode create() {
            return CApiTransitionsFactory.CharPtrToPythonStrictNodeGen.create();
        }

        public static CharPtrToPythonStrictNode getUncached() {
            return CApiTransitionsFactory.CharPtrToPythonStrictNodeGen.getUncached();
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(CApiContext.class)
    public abstract static class PythonToNativeInternalNode extends Node {

        public final long execute(Node inliningTarget, Object object) {
            return execute(inliningTarget, object, false);
        }

        public final long executeNewRef(Node inliningTarget, Object object) {
            return execute(inliningTarget, object, true);
        }

        @TruffleBoundary
        public static long executeUncached(Object obj, boolean needsTransfer) {
            return PythonToNativeInternalNodeGen.getUncached().execute(null, obj, needsTransfer);
        }

        @TruffleBoundary
        public static long executeNewRefUncached(Object obj) {
            Object promoted = EnsurePythonObjectNode.executeUncached(PythonContext.get(null), obj, false);
            return executeUncached(promoted, true);
        }

        abstract long execute(Node inliningTarget, Object object, boolean needsTransfer);

        @Specialization
        static long doInteger(int i, @SuppressWarnings("unused") boolean needsTransfer) {
            return HandlePointerConverter.intToPointer(i);
        }

        static boolean fitsInInt(Long l) {
            return PInt.fitsInInt(l);
        }

        @Specialization(guards = "fitsInInt(l)")
        static long doLong(Long l, @SuppressWarnings("unused") boolean needsTransfer) {
            return HandlePointerConverter.intToPointer(l.intValue());
        }

        @Specialization
        static long doFloat(Float f, @SuppressWarnings("unused") boolean needsTransfer) {
            return HandlePointerConverter.floatToPointer(f);
        }

        static boolean fitsInFloat(Double d) {
            return PFloat.fitsInFloat(d);
        }

        @Specialization(guards = "fitsInFloat(d)")
        static long doDouble(Double d, @SuppressWarnings("unused") boolean needsTransfer) {
            return HandlePointerConverter.floatToPointer(d.floatValue());
        }

        public static boolean mapsToNull(Object obj) {
            return PNone.NO_VALUE == obj || DescriptorDeleteMarker.INSTANCE == obj;
        }

        @Specialization(guards = "mapsToNull(obj)")
        @SuppressWarnings("unused")
        static long doNullValues(Node inliningTarget, Object obj, boolean needsTransfer) {
            return 0;
        }

        @Specialization
        static long doNative(Node inliningTarget, PythonAbstractNativeObject obj, boolean needsTransfer,
                        @Exclusive @Cached InlinedBranchProfile hasReplicatedNativeReferences,
                        @Exclusive @Cached UpdateStrongRefNode updateRefNode) {
            if (needsTransfer && PythonContext.get(inliningTarget).isNativeAccessAllowed()) {
                long newRefcnt = addNativeRefCount(obj.getPtr(), 1, false);
                /*
                 * If a native object was only referenced from managed (i.e. refcnt ==
                 * MANAGED_REFCNT), it may be that its native references were already replicated to
                 * Java and the referents are only weakly referenced because of that. If we now
                 * incref, the assumption under which the Python GC made the references weak, do no
                 * longer hold (the assumption is documented in 'gcmodule.c: move_weak_reachable').
                 * Since we incref'd and now give the object to native, it may happen that the Java
                 * wrapper dies and so it's references would die although the object is still
                 * referenced from native code. To avoid this, we need to update the references of
                 * the replicated native references.
                 */
                if (PythonLanguage.get(inliningTarget).getEngineOption(PythonOptions.PythonGC) &&
                                newRefcnt == MANAGED_REFCNT + 1 && obj.getReplicatedNativeReferences() != null) {
                    hasReplicatedNativeReferences.enter(inliningTarget);
                    Object[] referents = obj.getReplicatedNativeReferences();
                    for (int i = 0; i < referents.length; i++) {
                        if (referents[i] instanceof PythonObject pythonObject) {
                            updateRefNode.execute(inliningTarget, pythonObject, pythonObject.getRefCount());
                        }
                    }
                    LoopNode.reportLoopCount(inliningTarget, referents.length);
                }
            }
            return obj.getPtr();
        }

        @Specialization(guards = "isSpecialSingleton(singleton)")
        static long doSpecialSingletons(Node inliningTarget, PythonAbstractObject singleton, boolean needsTransfer) {
            long pointer = PythonContext.get(inliningTarget).getCApiContext().getSingletonNativeWrapper(singleton);
            assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
            // special singletons (e.g. PNone, PEllipsis, ..) are always immortal
            assert CApiTransitions.readNativeRefCount(HandlePointerConverter.pointerToStub(pointer)) == IMMORTAL_REFCNT;
            return pointer;
        }

        @Specialization
        static long doPythonObject(Node inliningTarget, PythonObject pythonObject, boolean needsTransfer,
                        @Exclusive @Cached FirstToNativeNode firstToNativeNode,
                        @Exclusive @Cached UpdateStrongRefNode updateRefNode) {
            CompilerAsserts.partialEvaluationConstant(needsTransfer);
            PythonContext context = PythonContext.get(inliningTarget);
            assert context.ownsGil();
            pollReferenceQueueIfPending(context);

            long pointer;
            if (!pythonObject.isNative()) {
                assert !CApiContext.isSpecialSingleton(pythonObject);
                boolean immortal = isImmortalPythonObject(context, pythonObject);
                pointer = firstToNativeNode.execute(inliningTarget, pythonObject, FirstToNativeNode.getInitialRefcnt(needsTransfer, immortal));
                pythonObject.setNativePointer(pointer);
            } else {
                if (needsTransfer) {
                    /*
                     * This creates a new reference to the object and the ownership is transferred
                     * to the C extension. Therefore, we need to make the reference strong such that
                     * we do not deallocate the object if it's no longer referenced in the
                     * interpreter. The interpreter will be notified by an upcall as soon as the
                     * object's refcount goes down to MANAGED_RECOUNT again.
                     */
                    long refCnt = pythonObject.incRef();
                    assert refCnt > MANAGED_REFCNT;
                    updateRefNode.execute(inliningTarget, pythonObject, refCnt);
                }
                pointer = pythonObject.getNativePointer();
            }
            assert pythonObject.isNative();
            assert !(ImageInfo.inImageRuntimeCode() && HandlePointerConverter.pointsToPyHandleSpace(pointer)) || pythonObject.nativeCompanion != null;
            assert !(ImageInfo.inImageRuntimeCode() && HandlePointerConverter.pointsToPyHandleSpace(pointer) && pythonObject.getRefCount() > MANAGED_REFCNT) ||
                            pythonObject.nativeCompanion.isStrongReference();
            assert !PythonOptions.detailedAssertionsEnabled() || isGcTrackedIfNecessary(pythonObject);
            return pointer;
        }

        @Specialization(replaces = {"doNative", "doNullValues", "doPythonObject"})
        static long doGeneric(Node inliningTarget, Object obj, boolean needsTransfer,
                        @Cached InlinedExactClassProfile classProfile,
                        @Exclusive @Cached InlinedBranchProfile hasReplicatedNativeReferences,
                        @Exclusive @Cached FirstToNativeNode firstToNativeNode,
                        @Exclusive @Cached UpdateStrongRefNode updateRefNode) {
            CompilerAsserts.partialEvaluationConstant(needsTransfer);
            PythonContext context = PythonContext.get(inliningTarget);
            assert context.ownsGil();
            pollReferenceQueueIfPending(context);

            Object profiled = classProfile.profile(inliningTarget, obj);

            // Step 1: box values in pointers if possible
            if (profiled instanceof Integer i) {
                return HandlePointerConverter.intToPointer(i);
            } else if (profiled instanceof Long l && PInt.fitsInInt(l)) {
                return HandlePointerConverter.intToPointer(l.intValue());
            } else if (profiled instanceof Float f) {
                return HandlePointerConverter.floatToPointer(f);
            } else if (profiled instanceof Double d && PFloat.fitsInFloat(d)) {
                return HandlePointerConverter.floatToPointer(d.floatValue());
            }

            // Step 2: handle values that map to NULL
            if (mapsToNull(profiled)) {
                return 0;
            }

            // Step 3: handle native objects
            if (profiled instanceof PythonAbstractNativeObject pythonAbstractNativeObject) {
                return doNative(inliningTarget, pythonAbstractNativeObject, needsTransfer, hasReplicatedNativeReferences, updateRefNode);
            }

            /*
             * Step 4: Special singletons (e.g. PNone) are context-independent. Their native
             * companions are stored in a special cache.
             */
            long pointer;
            if (CApiContext.isSpecialSingleton(profiled)) {
                pointer = context.getCApiContext().getSingletonNativeWrapper((PythonAbstractObject) profiled);
                assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
                // special singletons (e.g. PNone, PEllipsis, ..) are always immortal
                assert CApiTransitions.readNativeRefCount(HandlePointerConverter.pointerToStub(pointer)) == IMMORTAL_REFCNT;
                return pointer;
            }

            /*
             * Step 5: At this point, all objects are expected to be PythonObject. If not, then the
             * caller needs to promote the object. We cannot do it here because the promoted object
             * is then not kept alive and this may lead to deallocation.
             */
            PythonObject pythonObject = (PythonObject) profiled;
            assert !CApiContext.isSpecialSingleton(pythonObject);

            /*
             * Step 6: If the PythonObject is not already native, create the native companion. If it
             * already has a native companion, use it and maybe update the reference (strong/weak)
             * if the reference count is increased.
             */
            if (!pythonObject.isNative()) {
                boolean immortal = isImmortalPythonObject(context, pythonObject);
                pointer = firstToNativeNode.execute(inliningTarget, pythonObject, FirstToNativeNode.getInitialRefcnt(needsTransfer, immortal));
                pythonObject.setNativePointer(pointer);
            } else {
                if (needsTransfer) {
                    /*
                     * This creates a new reference to the object and the ownership is transferred
                     * to the C extension. Therefore, we need to make the reference strong such that
                     * we do not deallocate the object if it's no longer referenced in the
                     * interpreter. The interpreter will be notified by an upcall as soon as the
                     * object's refcount goes down to MANAGED_RECOUNT again.
                     */
                    long refCnt = pythonObject.incRef();
                    assert refCnt > MANAGED_REFCNT;
                    updateRefNode.execute(inliningTarget, pythonObject, refCnt);
                }
                pointer = pythonObject.getNativePointer();
            }
            assert pythonObject.isNative();
            assert !(ImageInfo.inImageRuntimeCode() && HandlePointerConverter.pointsToPyHandleSpace(pointer)) || pythonObject.nativeCompanion != null;
            assert !(ImageInfo.inImageRuntimeCode() && HandlePointerConverter.pointsToPyHandleSpace(pointer) && pythonObject.getRefCount() > MANAGED_REFCNT) ||
                            pythonObject.nativeCompanion.isStrongReference();
            assert !PythonOptions.detailedAssertionsEnabled() || isGcTrackedIfNecessary(pythonObject);
            return pointer;
        }

        /**
         * Determines if an arbitrary object is immortal.
         */
        public static boolean isImmortal(PythonContext context, Object object) {
            // boxable int/float values and any special singletons are immortal
            return object instanceof Integer ||
                            object instanceof Long l && PInt.fitsInInt(l) ||
                            object instanceof Float ||
                            object instanceof Double d && PFloat.fitsInFloat(d) ||
                            CApiContext.isSpecialSingleton(object) ||
                            object instanceof PythonObject pythonObject && isImmortalPythonObject(context, pythonObject);
        }

        /**
         * Static native classes, built-in classes, and singletons True/False are
         * immortal.
         */
        private static boolean isImmortalPythonObject(PythonContext context, PythonObject pythonObject) {
            assert !CApiContext.isSpecialSingleton(pythonObject);
            return pythonObject instanceof PythonBuiltinClass || context.getTrue() == pythonObject || context.getFalse() == pythonObject;
        }

        /**
         * Verify, if the object is correctly tracked by the Python GC if necessary.
         */
        @TruffleBoundary
        private static boolean isGcTrackedIfNecessary(PythonObject object) {
            // if Python GC is not enabled, we are fine
            if (!PythonLanguage.get(null).getEngineOption(PythonOptions.PythonGC)) {
                return true;
            }
            // an object won't be GC tracked if the reference is "weak" or if it is immortal
            long refCount = object.getRefCount();
            if (refCount == MANAGED_REFCNT || refCount == IMMORTAL_REFCNT) {
                return true;
            }

            // is_gc(type(delegate)) => tracked
            boolean isGc = (GetTypeFlagsNode.executeUncached(GetClassNode.executeUncached(object)) & TypeFlags.HAVE_GC) != 0;
            return !isGc || PyObjectGCTrackNode.isGcTracked(object.getNativePointer());
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    public abstract static class PythonToNativeNode extends CExtToNativeNode {

        @Specialization
        static long doGeneric(Object obj,
                        @Bind Node inliningTarget,
                        @Cached PythonToNativeInternalNode internalNode) {
            return internalNode.execute(inliningTarget, obj);
        }

        @NeverDefault
        public static PythonToNativeNode create() {
            return PythonToNativeNodeGen.create();
        }

        public static PythonToNativeNode getUncached() {
            return PythonToNativeNodeGen.getUncached();
        }
    }

    /**
     * Same as {@code PythonToNativeNode} but ensures that a new Python reference is returned.<br/>
     * Concept:<br/>
     * <p>
     * If the value to convert is a managed object or a Java primitive, we will (1) do nothing if a
     * fresh wrapper is created, or (2) increase the reference count by 1 if the wrapper already
     * exists.
     * </p>
     * <p>
     * If the value to convert is a {@link PythonAbstractNativeObject} (i.e. a wrapped native
     * pointer), the reference count will be increased by 1. This is necessary because if the
     * currently returning upcall function already got a new reference, it won't have increased the
     * refcnt but will eventually decreases it.<br/>
     * Consider following example:<br/>
     *
     * <pre>
     *     some.py: nativeLong0 * nativeLong1
     * </pre>
     *
     * Assume that {@code nativeLong0} is a native object with a native type. It will call
     * {@code nativeType->tp_as_number.nb_multiply}. This one then often uses
     * {@code PyNumber_Multiply} which should just pass through the newly created native reference.
     * But it will decrease the reference count since it wraps the gained native pointer. So, the
     * intermediate upcall should effectively not alter the refcnt which means that we need to
     * increase it since it will finally decrease it.
     * </p>
     */
    @GenerateUncached
    @GenerateInline(false)
    public abstract static class PythonToNativeNewRefNode extends CExtToNativeNode {

        @Specialization
        static long doGeneric(Object obj,
                        @Bind Node inliningTarget,
                        @Cached EnsurePythonObjectNode ensurePythonObjectNode,
                        @Cached PythonToNativeInternalNode internalNode) {
            /*
             * In case of a new reference, we can promote the object here (if necessary) because it
             * will be kept alive with a strong reference from the handle table.
             */
            Object promoted = ensurePythonObjectNode.execute(PythonContext.get(inliningTarget), obj, false);
            return internalNode.executeNewRef(inliningTarget, promoted);
        }

        @NeverDefault
        public static PythonToNativeNewRefNode create() {
            return PythonToNativeNewRefNodeGen.create();
        }

        public static PythonToNativeNewRefNode getUncached() {
            return PythonToNativeNewRefNodeGen.getUncached();
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class NativeToPythonInternalNode extends Node {

        public final Object execute(Node inliningTarget, long value) {
            return execute(inliningTarget, value, false, false);
        }

        public final Object executeTransfer(Node inliningTarget, long object) {
            return execute(inliningTarget, object, true, false);
        }

        public final Object executeTransferAndRelease(Node inliningTarget, long object) {
            return execute(inliningTarget, object, true, true);
        }

        abstract Object execute(Node inliningTarget, long value, boolean needsTransfer, boolean release);

        @TruffleBoundary
        public static Object executeUncached(long value, boolean needsTransfer) {
            return NativeToPythonInternalNodeGen.getUncached().execute(null, value, needsTransfer, false);
        }

        @Specialization
        @SuppressWarnings({"truffle-static-method", "truffle-sharing"})
        static Object doGeneric(Node inliningTarget, long pointer, boolean needsTransfer, boolean release,
                        @Cached InlinedConditionProfile isZeroProfile,
                        @Cached InlinedConditionProfile createNativeProfile,
                        @Cached InlinedConditionProfile isNativeProfile,
                        @Cached InlinedConditionProfile isNativeObjectProfile,
                        @Cached InlinedConditionProfile isHandleSpaceProfile,
                        @Exclusive @Cached InlinedExactClassProfile wrapperProfile,
                        @Exclusive @Cached UpdateStrongRefNode updateRefNode) {
            if (isZeroProfile.profile(inliningTarget, pointer == 0)) {
                return PNone.NO_VALUE;
            }

            PythonContext pythonContext = PythonContext.get(inliningTarget);
            HandleContext handleContext = pythonContext.handleContext;

            assert pythonContext.ownsGil();
            PythonAbstractObject result;
            if (isHandleSpaceProfile.profile(inliningTarget, HandlePointerConverter.pointsToPyHandleSpace(pointer))) {
                if (HandlePointerConverter.pointsToPyIntHandle(pointer)) {
                    return HandlePointerConverter.pointerToLong(pointer);
                } else if (HandlePointerConverter.pointsToPyFloatHandle(pointer)) {
                    return HandlePointerConverter.pointerToDouble(pointer);
                }
                if (ImageInfo.inImageRuntimeCode()) {
                    result = GraalPyVarObject.loadManagedObject(pythonContext.getCApiContext(), pointer);
                } else {
                    int idx = CStructAccess.readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
                    CApiNativeStub reference = nativeStubLookupGet(handleContext, pointer, idx);
                    if (reference instanceof PythonAbstractObject) {
                        result = (PythonAbstractObject) reference;
                    } else if (reference instanceof PythonObjectReference pythonObjectReference) {
                        result = pythonObjectReference.get();
                    } else {
                        assert reference == null;
                        /*
                         * Here we are encountering a weakref object that has died in the managed
                         * side, e.g. PReferenceType, but we kept alive in the native side, see
                         * pollReferenceQueueIfPending(). Though, if this happens to an object that
                         * shouldn't have died in the managed side, the native side should catch it
                         * with a null pointer check.
                         */
                        if (LOGGER.isLoggable(Level.FINE)) {
                            LOGGER.fine(PythonUtils.formatJString("managed weak reference has been collected: 0x%x", pointer));
                        }
                        return PNone.NO_VALUE;
                    }
                    if (result == null) {
                        int collecting = CStructAccess.readIntField(pythonContext.getCApiContext().getGCState(), CFields.GCState__collecting);
                        if (collecting == 1) {
                            return PNone.NO_VALUE;
                        }
                        CompilerDirectives.transferToInterpreterAndInvalidate();
                        throw CompilerDirectives.shouldNotReachHere("reference was collected: " + Long.toHexString(pointer));
                    }
                }
            } else {
                IdReference<?> lookup = nativeLookupGet(handleContext, pointer);
                PythonThreadState threadState = pythonContext.getThreadState(pythonContext.getLanguage());
                if (isNativeProfile.profile(inliningTarget, lookup != null)) {
                    Object ref = lookup.get();
                    if (createNativeProfile.profile(inliningTarget, ref == null)) {
                        if (LOGGER.isLoggable(Level.FINE)) {
                            LOGGER.fine(PythonUtils.formatJString("re-creating collected PythonAbstractNativeObject reference 0x%x", pointer));
                        }
                        return createAbstractNativeObject(pythonContext, threadState, handleContext, needsTransfer, pointer);
                    }
                    if (isNativeObjectProfile.profile(inliningTarget, ref instanceof PythonAbstractNativeObject)) {
                        if (needsTransfer) {
                            subNativeRefCount(pointer, 1);
                        }
                        return ref;
                    } else {
                        assert ref instanceof PythonAbstractObject;
                        result = (PythonAbstractObject) ref;
                    }
                } else {
                    return createAbstractNativeObject(pythonContext, threadState, handleContext, needsTransfer, pointer);
                }
            }
            return updateRef(inliningTarget, wrapperProfile, updateRefNode, needsTransfer, release, result);
        }

        /**
         * Resolves a object to its delegate and does appropriate reference count manipulation.
         *
         * @param node The inlining target for profiles.
         * @param wrapperProfile The object class profile.
         * @param transfer Indicates if ownership of the reference is transferred to managed space.
         * @param object The native object to unwrap.
         * @return The Python value contained in the native object.
         */
        static PythonAbstractObject updateRef(Node node, InlinedExactClassProfile wrapperProfile, UpdateStrongRefNode updateRefNode, boolean transfer, boolean release, PythonAbstractObject object) {
            PythonAbstractObject profiled = wrapperProfile.profile(node, object);
            assert !(profiled instanceof PythonAbstractNativeObject);
            if (transfer && profiled instanceof PythonObject pythonObject) {
                /*
                 * If 'transfer' is true, this means the ownership is transferred (in this case to
                 * the "interpreter"). We don't do reference counting in the interpreter, therefore
                 * we set the managed refcount once and never touch it again. Since the receiving
                 * object is a managed object, the refcount has already been initialized to
                 * MANAGED_REFCNT at the time the object was handed out to the C extension. If now
                 * the ownership is again transferred to the interpreter, then the native code
                 * *MUST* have done an incref and so the refcount must be greater than
                 * MANAGED_REFCNT.
                 */
                assert pythonObject.getRefCount() > MANAGED_REFCNT;
                updateRefNode.execute(node, pythonObject, pythonObject.decRef(), release);
            }
            return object;
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    public abstract static class NativeToPythonNode extends CExtToJavaNode {

        @TruffleBoundary
        public static Object executeRawUncached(long pointer) {
            return NativeToPythonNodeGen.getUncached().execute(pointer);
        }

        @TruffleBoundary
        public static Object executeUncached(long pointer) {
            return executeRawUncached(pointer);
        }

        @Specialization
        static Object doLong(long value,
                        @Bind Node inliningTarget,
                        @Shared @Cached NativeToPythonInternalNode nativeToPythonInternalNode) {
            return nativeToPythonInternalNode.execute(inliningTarget, value);
        }

        @NeverDefault
        public static NativeToPythonNode create() {
            return NativeToPythonNodeGen.create();
        }

        public static NativeToPythonNode getUncached() {
            return NativeToPythonNodeGen.getUncached();
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    public abstract static class NativeToPythonTransferNode extends CExtToJavaNode {

        @Specialization
        static Object doLong(long pointer,
                        @Bind Node inliningTarget,
                        @Shared @Cached NativeToPythonInternalNode nativeToPythonInternalNode) {
            return nativeToPythonInternalNode.executeTransfer(inliningTarget, pointer);
        }

        @NeverDefault
        public static NativeToPythonTransferNode create() {
            return NativeToPythonTransferNodeGen.create();
        }

        public static NativeToPythonTransferNode getUncached() {
            return NativeToPythonTransferNodeGen.getUncached();
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    public abstract static class NativeToPythonReturnNode extends CExtToJavaNode {

        @TruffleBoundary
        public static Object executeUncached(long pointer) {
            return NativeToPythonReturnNodeGen.getUncached().execute(pointer);
        }

        @Specialization
        static Object doLong(long pointer,
                        @Bind Node inliningTarget,
                        @Shared @Cached NativeToPythonInternalNode nativeToPythonInternalNode) {
            return nativeToPythonInternalNode.executeTransferAndRelease(inliningTarget, pointer);
        }

        @NeverDefault
        public static NativeToPythonReturnNode create() {
            return NativeToPythonReturnNodeGen.create();
        }

        public static NativeToPythonReturnNode getUncached() {
            return NativeToPythonReturnNodeGen.getUncached();
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    public abstract static class NativePtrToPythonNode extends PNodeWithContext {

        public abstract Object execute(long object, boolean stealing);

        @Specialization
        @SuppressWarnings({"truffle-static-method", "truffle-sharing"})
        static Object doNonWrapper(long pointer, boolean stealing,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile isZeroProfile,
                        @Cached InlinedConditionProfile createNativeProfile,
                        @Cached InlinedConditionProfile isNativeProfile,
                        @Cached InlinedConditionProfile isNativeObjectProfile,
                        @Cached InlinedConditionProfile isHandleSpaceProfile,
                        @Cached InlinedExactClassProfile wrapperProfile,
                        @Cached UpdateStrongRefNode updateRefNode) {

            assert PythonContext.get(null).ownsGil();
            CompilerAsserts.partialEvaluationConstant(stealing);
            PythonAbstractObject pythonAbstractObject;

            PythonContext pythonContext = PythonContext.get(inliningTarget);
            HandleContext handleContext = pythonContext.handleContext;

            if (isZeroProfile.profile(inliningTarget, pointer == 0)) {
                return PNone.NO_VALUE;
            }
            assert pythonContext.ownsGil();
            if (isHandleSpaceProfile.profile(inliningTarget, HandlePointerConverter.pointsToPyHandleSpace(pointer))) {
                if (HandlePointerConverter.pointsToPyIntHandle(pointer)) {
                    return HandlePointerConverter.pointerToLong(pointer);
                } else if (HandlePointerConverter.pointsToPyFloatHandle(pointer)) {
                    return HandlePointerConverter.pointerToDouble(pointer);
                }
                if (ImageInfo.inImageRuntimeCode()) {
                    pythonAbstractObject = GraalPyVarObject.loadManagedObject(pythonContext.getCApiContext(), pointer);
                } else {
                    int idx = readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
                    CApiNativeStub reference = nativeStubLookupGet(handleContext, pointer, idx);
                    if (reference instanceof PythonAbstractObject) {
                        pythonAbstractObject = (PythonAbstractObject) reference;
                    } else if (reference instanceof PythonObjectReference pythonObjectReference) {
                        pythonAbstractObject = pythonObjectReference.get();
                    } else {
                        assert reference == null;
                        CompilerDirectives.transferToInterpreterAndInvalidate();
                        throw CompilerDirectives.shouldNotReachHere("reference was freed: " + Long.toHexString(pointer));
                    }
                    if (pythonAbstractObject == null) {
                        CompilerDirectives.transferToInterpreterAndInvalidate();
                        throw CompilerDirectives.shouldNotReachHere("reference was collected: " + Long.toHexString(pointer));
                    }
                }
            } else {
                IdReference<?> lookup = nativeLookupGet(handleContext, pointer);
                PythonThreadState threadState = pythonContext.getThreadState(pythonContext.getLanguage());
                if (isNativeProfile.profile(inliningTarget, lookup != null)) {
                    Object ref = lookup.get();
                    if (createNativeProfile.profile(inliningTarget, ref == null)) {
                        if (LOGGER.isLoggable(Level.FINE)) {
                            LOGGER.fine(PythonUtils.formatJString("re-creating collected PythonAbstractNativeObject reference 0x%x", pointer));
                        }
                        return createAbstractNativeObject(pythonContext, threadState, handleContext, stealing, pointer);
                    }
                    if (isNativeObjectProfile.profile(inliningTarget, ref instanceof PythonAbstractNativeObject)) {
                        if (stealing) {
                            subNativeRefCount(pointer, 1);
                        }
                        return ref;
                    } else {
                        assert ref instanceof PythonAbstractObject;
                        pythonAbstractObject = (PythonAbstractObject) ref;
                    }
                } else {
                    return createAbstractNativeObject(pythonContext, threadState, handleContext, stealing, pointer);
                }
            }
            return NativeToPythonInternalNode.updateRef(inliningTarget, wrapperProfile, updateRefNode, stealing, false, pythonAbstractObject);
        }
    }

    /**
     * Very similar to {@link NativePtrToPythonNode}, this node resolves a native pointer (given as
     * Java {@code long}) to a Python object. However, it will never create a fresh
     * {@link PythonAbstractNativeObject} for a native object (it will only return one if it already
     * exists). Also, this node won't fail if a tagged pointer is given and the underlying managed
     * object was collected in the meantime. This is because it may happen that the native object
     * stub of a managed object is in the GC list and while processing it (e.g. replicating the
     * native references), the Java GC may collect it. In such cases, we don't want to fail but
     * return {@code null}.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class GcNativePtrToPythonNode extends PNodeWithContext {

        @TruffleBoundary
        public static Object executeUncached(long pointer) {
            return CApiTransitionsFactory.GcNativePtrToPythonNodeGen.getUncached().execute(null, pointer);
        }

        public abstract Object execute(Node inliningTarget, long pointer);

        @Specialization
        static Object doLong(Node inliningTarget, long pointer,
                        @Cached InlinedBranchProfile isNativeProfile,
                        @Cached InlinedConditionProfile isHandleSpaceProfile) {

            PythonContext pythonContext = PythonContext.get(inliningTarget);
            HandleContext handleContext = pythonContext.handleContext;

            assert pointer != 0;
            assert pythonContext.ownsGil();
            if (isHandleSpaceProfile.profile(inliningTarget, HandlePointerConverter.pointsToPyHandleSpace(pointer))) {
                if (HandlePointerConverter.pointsToPyIntHandle(pointer)) {
                    return HandlePointerConverter.pointerToLong(pointer);
                } else if (HandlePointerConverter.pointsToPyFloatHandle(pointer)) {
                    return HandlePointerConverter.pointerToDouble(pointer);
                }
                PythonObject pythonObject;
                if (ImageInfo.inImageRuntimeCode()) {
                    pythonObject = (PythonObject) GraalPyVarObject.loadManagedObject(pythonContext.getCApiContext(), pointer);
                } else {
                    int idx = readIntField(HandlePointerConverter.pointerToStub(pointer), CFields.GraalPyObject__handle_table_index__i);
                    CApiNativeStub reference = nativeStubLookupGet(handleContext, pointer, idx);
                    if (reference instanceof PythonObject) {
                        pythonObject = (PythonObject) reference;
                    } else if (reference instanceof PythonObjectReference pythonObjectReference) {
                        pythonObject = pythonObjectReference.get();
                    } else {
                        assert reference == null;
                        /*
                         * This should really not happen since it most likely means that we accessed
                         * free'd memory to read the handle table index.
                         */
                        CompilerDirectives.transferToInterpreterAndInvalidate();
                        throw CompilerDirectives.shouldNotReachHere("reference was freed: " + Long.toHexString(pointer));
                    }
                }
                return pythonObject;
            } else {
                IdReference<?> lookup = nativeLookupGet(handleContext, pointer);
                Object referent;
                if (lookup != null && (referent = lookup.get()) != null) {
                    isNativeProfile.enter(inliningTarget);
                    assert referent instanceof PythonAbstractNativeObject || referent instanceof PythonObject;
                    return referent;
                }
                return null;
            }
        }
    }

    /**
     * Resolves a native pointer of type {@code PyTypeObject *} to a {@link PythonAbstractClass}
     * object or {@link PNone#NO_VALUE}. This node is semantically equivalent to
     * {@link NativeToPythonInternalNode} but uses a fast index-based lookup. This node cannot
     * transfer ownership of the reference (i.e. won't manipulate the refcount).
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class NativeToPythonClassInternalNode extends Node {

        @TruffleBoundary
        public static Object executeUncached(long value) {
            return NativeToPythonClassInternalNodeGen.getUncached().execute(null, value);
        }

        public abstract Object execute(Node inliningTarget, long value);

        @Specialization
        static Object doGeneric(Node inliningTarget, long pointer,
                        @Cached InlinedConditionProfile isZeroProfile,
                        @Cached InlinedBranchProfile createNativeProfile) {
            if (isZeroProfile.profile(inliningTarget, pointer == 0)) {
                return PNone.NO_VALUE;
            }

            PythonContext pythonContext = PythonContext.get(inliningTarget);
            HandleContext handleContext = pythonContext.handleContext;

            assert pythonContext.ownsGil();
            IdReference<?> lookup;

            int typeLookupTableIdx = readIntField(pointer, CFields.PyTypeObject__tp_version_tag);
            if (typeLookupTableIdx != 0) {
                // fast index-based lookup
                lookup = nativeTypeLookupGet(handleContext, pointer, typeLookupTableIdx);
            } else {
                // generic HashMap-based lookup
                lookup = nativeLookupGet(handleContext, pointer);
            }

            Object clazz;
            if (lookup == null || (clazz = lookup.get()) == null) {
                createNativeProfile.enter(inliningTarget);
                // this may only happen for native types otherwise we are using a dangling pointer
                assert lookup == null || lookup instanceof NativeObjectReference;
                if (LOGGER.isLoggable(Level.FINE)) {
                    LOGGER.fine(PythonUtils.formatJString("re-creating collected PythonNativeClass reference 0x%x", pointer));
                }
                return recreatePythonNativeClass(pythonContext, handleContext, pointer);
            }
            assert clazz instanceof PythonAbstractClass;
            return clazz;
        }
    }

    @GenerateUncached
    @GenerateInline(false)
    public abstract static class NativeToPythonClassNode extends CExtToJavaNode {

        @TruffleBoundary
        public static Object executeUncached(long obj) {
            return NativeToPythonClassNodeGen.getUncached().execute(obj);
        }

        @Specialization
        static Object doLong(long value,
                        @Bind Node inliningTarget,
                        @Shared @Cached NativeToPythonClassInternalNode nativeToPythonInternalNode) {
            return nativeToPythonInternalNode.execute(inliningTarget, value);
        }

        @NeverDefault
        public static NativeToPythonClassNode create() {
            return NativeToPythonClassNodeGen.create();
        }

        public static NativeToPythonClassNode getUncached() {
            return NativeToPythonClassNodeGen.getUncached();
        }
    }

    private static final Unsafe UNSAFE = PythonUtils.initUnsafe();
    private static final int TP_REFCNT_OFFSET = 0;
    private static long tstateGraalpyDeallocatingOffset = -1;
    private static long graalpyDeallocatingItemsOffset = -1;
    private static long graalpyDeallocatingLenOffset = -1;
    private static long graalpyDeallocatingCapacityOffset = -1;

    public static void initializeThreadStateDeallocatingOffsets() {
        if (tstateGraalpyDeallocatingOffset == -1) {
            tstateGraalpyDeallocatingOffset = CFields.PyThreadState__graalpy_deallocating.offset();
            graalpyDeallocatingItemsOffset = CFields.GraalPyDeallocState__items.offset();
            graalpyDeallocatingLenOffset = CFields.GraalPyDeallocState__len.offset();
            graalpyDeallocatingCapacityOffset = CFields.GraalPyDeallocState__capacity.offset();
        }
    }

    @TruffleBoundary
    private static boolean isDeallocatingSlowPath(long pointer) {
        PythonContext context = PythonContext.get(null);
        PythonThreadState threadState = context.getThreadState(context.getLanguage());
        if (!threadState.isNativeThreadStateInitialized()) {
            return false;
        }
        long threadStatePointer = threadState.getNativePointer();
        return isDeallocating(pointer, threadStatePointer);
    }

    private static boolean isDeallocating(long pointer, long threadStatePointer) {
        assert tstateGraalpyDeallocatingOffset != -1 : "thread-state deallocating offsets not initialized";
        assert threadStatePointer != 0;
        long deallocatingState = threadStatePointer + tstateGraalpyDeallocatingOffset;
        int length = UNSAFE.getInt(deallocatingState + graalpyDeallocatingLenOffset);
        if (length <= 0) {
            return false;
        }
        int capacity = UNSAFE.getInt(deallocatingState + graalpyDeallocatingCapacityOffset);
        assert length <= capacity : PythonUtils.formatJString("invalid deallocating stack size for tstate 0x%x (%d/%d)", threadStatePointer, length, capacity);
        long deallocatingArray = UNSAFE.getAddress(deallocatingState + graalpyDeallocatingItemsOffset);
        assert deallocatingArray != 0;
        for (int i = 0; i < length; i++) {
            if (UNSAFE.getAddress(deallocatingArray + i * NativeMemory.POINTER_SIZE) == pointer) {
                return true;
            }
        }
        return false;
    }

    private static long addNativeRefCount(long pointer, long refCntDelta, boolean ignoreIfDead) {
        assert PythonContext.get(null).isNativeAccessAllowed();
        assert PythonContext.get(null).ownsGil();
        boolean isLoggableFinest = LOGGER.isLoggable(Level.FINEST);
        if (isLoggableFinest) {
            LOGGER.finest(PythonUtils.formatJString("addNativeRefCount %x ? + %d", pointer, refCntDelta));
        }
        long refCount = UNSAFE.getLong(pointer + TP_REFCNT_OFFSET);
        if (ignoreIfDead && refCount == 0) {
            return 0;
        }
        if (refCount == IMMORTAL_REFCNT) {
            return IMMORTAL_REFCNT;
        }
        assert (refCount & 0xFFFFFFFF00000000L) == 0 : String.format("suspicious refcnt value during managed adjustment for %016x (%d %016x + %d)\n", pointer, refCount, refCount, refCntDelta);
        assert (refCount + refCntDelta) > 0 : String.format("refcnt reached zero during managed adjustment for %016x (%d %016x + %d)\n", pointer, refCount, refCount, refCntDelta);

        if (isLoggableFinest) {
            LOGGER.finest(PythonUtils.formatJString("addNativeRefCount %x %x %d + %d", pointer, refCount, refCount, refCntDelta));
        }

        assert !PythonOptions.detailedAssertionsEnabled() || !isDeallocatingSlowPath(pointer);
        UNSAFE.putLong(pointer + TP_REFCNT_OFFSET, refCount + refCntDelta);
        return refCount + refCntDelta;
    }

    public static long subNativeRefCount(long pointer, long refCntDelta) {
        assert PythonContext.get(null).isNativeAccessAllowed();
        assert PythonContext.get(null).ownsGil();
        assert !PythonOptions.detailedAssertionsEnabled() || !isDeallocatingSlowPath(pointer);
        long refCount = UNSAFE.getLong(pointer + TP_REFCNT_OFFSET);
        if (refCount == IMMORTAL_REFCNT) {
            return IMMORTAL_REFCNT;
        }
        assert (refCount & 0xFFFFFFFF00000000L) == 0 : String.format("suspicious refcnt value during managed adjustment for %016x (%d %016x - %d)\n", pointer, refCount, refCount, refCntDelta);
        assert (refCount - refCntDelta) >= 0 : String.format("refcnt below zero during managed adjustment for %016x (%d %016x - %d)\n", pointer, refCount, refCount, refCntDelta);

        if (LOGGER.isLoggable(Level.FINEST)) {
            LOGGER.finest(PythonUtils.formatJString("subNativeRefCount %x %x %d + %d", pointer, refCount, refCount, refCntDelta));
        }

        UNSAFE.putLong(pointer + TP_REFCNT_OFFSET, refCount - refCntDelta);
        return refCount - refCntDelta;
    }

    public static long readNativeRefCount(long pointer) {
        assert PythonContext.get(null).isNativeAccessAllowed();
        assert PythonContext.get(null).ownsGil();
        long refCount = UNSAFE.getLong(pointer + TP_REFCNT_OFFSET);
        assert refCount == IMMORTAL_REFCNT || (refCount & 0xFFFFFFFF00000000L) == 0 : String.format("suspicious refcnt value for %016x (%d %016x)\n", pointer, refCount, refCount);
        if (LOGGER.isLoggable(Level.FINEST)) {
            LOGGER.finest(PythonUtils.formatJString("readNativeRefCount(%x) = %d (%x)", pointer, refCount, refCount));
        }
        return refCount;
    }

    public static void writeNativeRefCount(long pointer, long newValue) {
        assert PythonContext.get(null).isNativeAccessAllowed();
        assert PythonContext.get(null).ownsGil();
        assert newValue > 0 : PythonUtils.formatJString("refcnt value to write below zero for %016x (%d %016x)\n", pointer, newValue, newValue);
        if (LOGGER.isLoggable(Level.FINEST)) {
            LOGGER.finest(PythonUtils.formatJString("writeNativeRefCount(%x, %d (%x))", pointer, newValue, newValue));
        }
        UNSAFE.putLong(pointer + TP_REFCNT_OFFSET, newValue);
    }

    private static PythonAbstractNativeObject createAbstractNativeObject(PythonContext pythonContext, PythonThreadState threadState, HandleContext handleContext, boolean transfer, long pointer) {
        pollReferenceQueueIfPending(pythonContext);
        PythonAbstractNativeObject result = new PythonAbstractNativeObject(pointer);
        long refCntDelta = MANAGED_REFCNT - (transfer ? 1 : 0);
        /*
         * Some APIs might be called from tp_dealloc/tp_del/tp_finalize while the native object is
         * already dying. In that case we don't want to create a new reference, since that would
         * resurrect the object and we would end up deallocating it twice.
         */
        boolean isDeallocating = threadState.isNativeThreadStateInitialized() && isDeallocating(pointer, threadState.getNativePointer());
        if (!isDeallocating && addNativeRefCount(pointer, refCntDelta, true) > 0) {
            NativeObjectReference ref = new NativeObjectReference(handleContext, result, pointer);
            nativeLookupPut(handleContext, pointer, ref);
        } else if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(PythonUtils.formatJString("createAbstractNativeObject: creating PythonAbstractNativeObject for a dying object (reason: %s): 0x%x",
                            isDeallocating ? "deallocating" : "refcount 0", pointer));
        }

        return result;
    }

    /**
     * Re-creates a {@link PythonNativeClass} that died because there were no more references from
     * the managed side. This method is similar to {@link #createAbstractNativeObject} but assumes
     * that the pointer is of type {@link CStructs#PyTypeObject} and will also set up the fast type
     * lookup. It attempts to reuse the slot in the native type lookup table by reading the existing
     * index from the native {@code PyTypeObject}.
     */
    @TruffleBoundary
    private static PythonNativeClass recreatePythonNativeClass(PythonContext pythonContext, HandleContext handleContext, long pointer) {
        pollReferenceQueueIfPending(pythonContext);
        PythonAbstractNativeObject result = new PythonAbstractNativeObject(pointer);
        /*
         * Some APIs might be called from tp_dealloc/tp_del/tp_finalize where the refcount is 0. In
         * that case we don't want to create a new reference, since that would resurrect the object
         * and we would end up deallocating it twice.
         */
        long refCount = addNativeRefCount(pointer, MANAGED_REFCNT, true);
        if (refCount > 0) {
            NativeObjectReference ref = new NativeObjectReference(handleContext, result, pointer);
            nativeLookupPut(handleContext, pointer, ref);
            int typeLookupIdx = readIntField(pointer, CFields.PyTypeObject__tp_version_tag);
            if (typeLookupIdx != 0) {
                nativeTypeLookupUpdate(handleContext, typeLookupIdx, ref);
            }
        } else if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(PythonUtils.formatJString("createPythonNativeClass: creating PythonNativeClass for a dying object (refcount 0): 0x%x", pointer));
        }

        return result;
    }

    @TruffleBoundary
    public static boolean isBackendPointerObject(Object obj) {
        return obj != null && obj.getClass().toString().contains("NativePointer");
    }

    /**
     * Same as {@link UpdateHandleTableReferenceNode} but the handle table reference is directly
     * accessed via {@link PythonObject#ref}. This node should be used of you have the
     * {@link PythonObject} at hand.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class UpdateStrongRefNode extends Node {

        public final void execute(Node inliningTarget, PythonObject pythonObject, long refCount) {
            if (refCount != IMMORTAL_REFCNT) {
                execute(inliningTarget, pythonObject, refCount > MANAGED_REFCNT, false, false);
            }
        }

        public final void execute(Node inliningTarget, PythonObject pythonObject, long refCount, boolean release) {
            if (refCount != IMMORTAL_REFCNT) {
                execute(inliningTarget, pythonObject, refCount > MANAGED_REFCNT, release, false);
            }
        }

        protected abstract void execute(Node inliningTarget, PythonObject pythonObject, boolean setStrong, boolean release, boolean keepInGcList);

        @Specialization
        static void doGeneric(Node inliningTarget, PythonObject pythonObject, boolean setStrong, boolean release, boolean keepInGcList,
                        @Cached InlinedBranchProfile hasWeakRef,
                        @Cached PyObjectGCTrackNode gcTrackNode,
                        @Cached GCListRemoveNode gcListRemoveNode,
                        @Cached InlinedConditionProfile isGcProfile,
                        @Cached GetPythonObjectClassNode getClassNode,
                        @Cached(inline = false) GetTypeFlagsNode getTypeFlagsNode,
                        @Cached StringMaterializeNode stringMaterializeNode) {
            assert CompilerDirectives.isPartialEvaluationConstant(release);
            assert CompilerDirectives.isPartialEvaluationConstant(keepInGcList);
            assert pythonObject.getRefCount() != IMMORTAL_REFCNT;

            boolean isLoggable = LOGGER.isLoggable(Level.FINER);
            long taggedPointer = pythonObject.getNativePointer();

            /*
             * On SVM, some managed objects don't have a pinned native companion object because we
             * allocate a full data structure in off-heap memory. For example, we do so for Python
             * classes and native dict subtypes. Such objects will have a PythonObjectReference.
             */
            if (ImageInfo.inImageCode() && HandlePointerConverter.pointsToPyHandleSpace(taggedPointer)) {
                assert pythonObject.nativeCompanion != null;
                UpdateHandleTableReferenceNode.handleNativeCompanion(inliningTarget, PythonContext.get(inliningTarget), pythonObject.nativeCompanion, taggedPointer,
                                setStrong, keepInGcList, isLoggable,
                                getClassNode, getTypeFlagsNode, gcTrackNode, gcListRemoveNode);
                return;
            }

            /*
             * There are two cases: (1) the pythonObject has a PythonObjectReference, and (2)
             * doesn't have one. In case of (2), the object was strongly referenced so far and we
             * may now need to introduce a weak reference.
             */
            PythonObjectReference pythonObjectReference;
            if ((pythonObjectReference = pythonObject.ref) != null) {
                hasWeakRef.enter(inliningTarget);
                UpdateHandleTableReferenceNode.handlePythonObjectReference(inliningTarget, pythonObjectReference, taggedPointer, pythonObjectReference.handleTableIndex,
                                setStrong, keepInGcList, isLoggable,
                                gcTrackNode, gcListRemoveNode);
                Reference.reachabilityFence(pythonObject);
            } else if (!setStrong) {
                // 'pythonObject.ref == null' -> reference is strong

                assert !ImageInfo.inImageRuntimeCode();

                HandleContext handleContext = PythonContext.get(inliningTarget).handleContext;
                long untaggedPointer = HandlePointerConverter.pointerToStub(taggedPointer);
                int handleTableIndex = readIntField(untaggedPointer, CFields.GraalPyObject__handle_table_index__i);
                assert nativeStubLookupGet(handleContext, taggedPointer, handleTableIndex) == pythonObject;

                UpdateHandleTableReferenceNode.makeDirectReferenceWeak(inliningTarget, handleContext, pythonObject, taggedPointer, handleTableIndex,
                                release, keepInGcList, isLoggable,
                                gcListRemoveNode, isGcProfile, getClassNode, getTypeFlagsNode, stringMaterializeNode);
            }
        }
    }

    /**
     * Adjusts the handle table reference of a PythonObject to be weak (if
     * {@code refCount <= MANAGED_REFCNT}) or to be strong (if {@code refCount > MANAGED_REFCNT}).
     * The handle table reference is identified by the native (tagged) pointer of the managed object
     * and the handle table index. This node needs to be called every time the reference count of a
     * native companion is changed. Therefore, immortal objects don't need this operation.
     *
     * Additionally, if the reference to the PythonObject is up to be made weak and the object is a
     * tracked GC object, it will be removed from the GC list. This is necessary because weak
     * objects may die anytime but if their native companion is still reachable from the GC list, we
     * will fail resolving the object for replicating the native references.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class UpdateHandleTableReferenceNode extends Node {

        public final void execute(Node inliningTarget, HandleContext handleContext, long pointer, int handleTableIndex, long refCount) {
            if (refCount != IMMORTAL_REFCNT) {
                execute(inliningTarget, handleContext, pointer, handleTableIndex, refCount > MANAGED_REFCNT, false);
            }
        }

        @TruffleBoundary
        public static void executeUncached(HandleContext handleContext, long pointer, int handleTableIndex, long refCount) {
            CApiTransitionsFactory.UpdateHandleTableReferenceNodeGen.getUncached().execute(null, handleContext, pointer, handleTableIndex, refCount);
        }

        /**
         * Makes the handle table reference of the given wrapper weak but keeps the native object
         * stub in the GC list (if currently contained in any). The only valid use case for this
         * method is when iterating over all objects of a GC list, calling this method on each
         * object and in the end, dropping the whole GC list.
         */
        public final void clearStrongRefButKeepInGCList(Node inliningTarget, HandleContext handleContext, long pointer, int handleTableIndex) {
            execute(inliningTarget, handleContext, pointer, handleTableIndex, false, true);
        }

        @TruffleBoundary
        public static void clearStrongRefButKeepInGCListUncached(HandleContext handleContext, long pointer, int handleTableIndex) {
            CApiTransitionsFactory.UpdateHandleTableReferenceNodeGen.getUncached().clearStrongRefButKeepInGCList(null, handleContext, pointer, handleTableIndex);
        }

        protected abstract void execute(Node inliningTarget, HandleContext handleContext, long pointer, int handleTableIndex, boolean setStrong, boolean keepInGcList);

        @Specialization
        static void doGeneric(Node inliningTarget, HandleContext handleContext, long taggedPointer, int handleTableIndex, boolean setStrong, boolean keepInGcList,
                        @Cached InlinedBranchProfile hasWeakRef,
                        @Cached PyObjectGCTrackNode gcTrackNode,
                        @Cached GCListRemoveNode gcListRemoveNode,
                        @Cached InlinedConditionProfile isGcProfile,
                        @Cached GetPythonObjectClassNode getClassNode,
                        @Cached(inline = false) GetTypeFlagsNode getTypeFlagsNode) {
            assert CompilerDirectives.isPartialEvaluationConstant(keepInGcList);

            boolean isLoggable = LOGGER.isLoggable(Level.FINER);

            /*
             * There are two cases: (1) the pythonObject has a PythonObjectReference, and (2)
             * doesn't have one. In case of (2), the object was strongly referenced so far and we
             * may now need to introduce a weak reference.
             */
            assert HandlePointerConverter.pointsToPyHandleSpace(taggedPointer);
            assert !HandlePointerConverter.pointsToPyIntHandle(taggedPointer);
            assert !HandlePointerConverter.pointsToPyFloatHandle(taggedPointer);

            if (ImageInfo.inImageCode()) {
                PythonContext context = PythonContext.get(inliningTarget);
                GraalPyVarObject nativeCompanion = GraalPyVarObject.fromTaggedPointer(context.getCApiContext(), taggedPointer);
                handleNativeCompanion(inliningTarget, context, nativeCompanion, taggedPointer,
                                setStrong, keepInGcList, isLoggable,
                                getClassNode, getTypeFlagsNode, gcTrackNode, gcListRemoveNode);
                return;
            }

            CApiNativeStub ref = nativeStubLookupGet(handleContext, taggedPointer, handleTableIndex);
            if (ref instanceof PythonObjectReference pythonObjectReference) {
                hasWeakRef.enter(inliningTarget);
                handlePythonObjectReference(inliningTarget, pythonObjectReference, taggedPointer, handleTableIndex,
                                setStrong, keepInGcList, isLoggable,
                                gcTrackNode, gcListRemoveNode);
            } else if (!setStrong) {
                // no PythonObjectReference in the handle table -> reference is strong

                /*
                 * At this point, it must be a PythonObject because all PythonAbstractObjects that
                 * are not PythonObject (e.g. PEllipsis and such) are immortal and cannot be made
                 * weak.
                 */
                assert ref instanceof PythonObject;
                PythonObject pythonObject = (PythonObject) ref;
                assert pythonObject.ref == null;

                // note: parameter 'stringMaterializeNode' can be null because 'release' is false
                makeDirectReferenceWeak(inliningTarget, handleContext, pythonObject, taggedPointer, handleTableIndex,
                                false, keepInGcList, isLoggable,
                                gcListRemoveNode, isGcProfile, getClassNode, getTypeFlagsNode, null);
            }
        }

        static void handlePythonObjectReference(Node inliningTarget, PythonObjectReference pythonObjectReference, long taggedPointer, int handleTableIndex,
                        boolean setStrong, boolean keepInGcList, boolean isLoggable,
                        PyObjectGCTrackNode gcTrackNode,
                        GCListRemoveNode gcListRemoveNode) {
            assert pythonObjectReference.handleTableIndex == handleTableIndex;
            assert pythonObjectReference.pointer == taggedPointer;
            if (setStrong && !pythonObjectReference.isStrongReference()) {
                PythonObject pythonObject = pythonObjectReference.get();
                if (pythonObject == null) {
                    CompilerDirectives.transferToInterpreterAndInvalidate();
                    throw CompilerDirectives.shouldNotReachHere("reference was collected: 0x" + Long.toHexString(taggedPointer));
                }
                if (isLoggable) {
                    logWeakToStrong(taggedPointer, handleTableIndex, pythonObject);
                }
                pythonObjectReference.setStrongReference(pythonObject);
                if (pythonObjectReference.gc) {
                    gcTrackNode.executeOp(inliningTarget, taggedPointer);
                }
            } else if (!setStrong && pythonObjectReference.isStrongReference()) {
                if (isLoggable) {
                    logStrongToWeak(taggedPointer, handleTableIndex, pythonObjectReference.strongReference);
                }
                if (!keepInGcList && pythonObjectReference.gc) {
                    gcListRemoveNode.executeOp(inliningTarget, taggedPointer);
                }
                pythonObjectReference.setStrongReference(null);
            }
        }

        static void makeDirectReferenceWeak(Node inliningTarget, HandleContext handleContext, PythonObject pythonObject, long taggedPointer, int handleTableIndex,
                        boolean release, boolean keepInGcList, boolean isLoggable,
                        GCListRemoveNode gcListRemoveNode,
                        InlinedConditionProfile isGcProfile,
                        GetPythonObjectClassNode getClassNode,
                        GetTypeFlagsNode getTypeFlagsNode,
                        StringMaterializeNode stringMaterializeNode) {
            assert !ImageInfo.inImageRuntimeCode();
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
            if (release) {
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
                freeNativeStub(context.getCApiContext(), taggedPointer, isGcProfile.profile(inliningTarget, gc));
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
                if (!keepInGcList && gc) {
                    gcListRemoveNode.executeOp(inliningTarget, pythonObject.getNativePointer());
                }
            }
        }

        static void handleNativeCompanion(Node inliningTarget, PythonContext context, GraalPyVarObject nativeCompanion, long taggedPointer,
                        boolean setStrong, boolean keepInGcList, boolean isLoggable,
                        GetPythonObjectClassNode getClassNode,
                        GetTypeFlagsNode getTypeFlagsNode,
                        PyObjectGCTrackNode gcTrackNode,
                        GCListRemoveNode gcListRemoveNode) {
            assert ImageInfo.inImageCode();
            assert nativeCompanion.graalPyVarObjectToTaggedPointer(context.getCApiContext()) == taggedPointer;

            boolean isStrong = nativeCompanion.isStrongReference();
            if (setStrong && !isStrong) {
                if (nativeCompanion.next == null) {
                    CApiTransitions.keepAliveListPut(context.handleContext, nativeCompanion);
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
                } else {
                    if (nativeCompanion.gcNext != 0) {
                        assert (GetTypeFlagsNode.executeUncached(GetClassNode.executeUncached(nativeCompanion.managedObject)) & TypeFlags.HAVE_GC) != 0;
                        gcListRemoveNode.executeOp(inliningTarget, taggedPointer);
                    }
                    CApiTransitions.keepAliveListRemove(context.handleContext, nativeCompanion);
                }
                assert !nativeCompanion.isStrongReference();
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
    }
}
