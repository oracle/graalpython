/*
 * Copyright (c) 2025, 2026, Oracle and/or its affiliates. All rights reserved.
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

import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeImagePinningSupport.USE_PINNED_NATIVE_COMPANIONS;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeImagePinningSupport.allocate;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeImagePinningSupport.allocateLongArray;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeImagePinningSupport.addressOfPinnedArray;

import java.lang.reflect.Field;
import java.util.function.ToLongFunction;
import java.util.logging.Level;

import org.graalvm.nativeimage.Platform;
import org.graalvm.nativeimage.Platforms;

import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.CApiNativeStub;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.NativeStorageReference;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructs;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.nativeaccess.NativeMemory;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.utilities.TruffleWeakReference;

public class PinnedGraalPyObject implements CApiNativeStub {

    private static final TruffleLogger LOGGER = CApiContext.getLogger(PinnedGraalPyObject.class);

    /*
     * NOTE: all fields must be registered for reflective access since some of them are not accessed
     * from Java and may be removed which results in an incompatible layout.
     */
    private Object managedObject;
    private PinnedGraalPyObject next;
    private PinnedGraalPyObject prev;
    private long gcNext;
    private long gcPrev;
    private long obRefcnt;
    private long obType;
    private long handleTableIndex; /* unused */

    private PinnedGraalPyObject() {
    }

    long allocateUnicodeData(long byteLength) {
        throw CompilerDirectives.shouldNotReachHere("Unicode data requested from a non-Unicode native companion");
    }

    long allocateUnicodeUtf8(long byteLength) {
        throw CompilerDirectives.shouldNotReachHere("UTF-8 data requested from a non-Unicode native companion");
    }

    /** Returns the data array, or null when the data buffer uses off-heap fallback storage. */
    final long[] getPinnedUnicodeData() {
        if (!(this instanceof PinnedGraalPyUnicodeObjectRefs unicode) || unicode.data == 0) {
            throw invalidUnicodeStorage("Unicode data buffer is not allocated");
        }
        Object storage = unicode.auxiliaryStorage;
        if (storage instanceof UnicodeBufferOwners buffers) {
            storage = buffers.data;
        }
        if (storage instanceof long[] array) {
            assert addressOfPinnedArray(array) == unicode.data;
            return array;
        }
        if (storage instanceof NativeStorageReference) {
            return null;
        }
        throw invalidUnicodeStorage("unknown data buffer storage");
    }

    private static final class PinnedGraalPyVarObject extends PinnedGraalPyObject {
        public long obSize;
        public long obItem;
    }

    private static final class PinnedGraalPyFloatObject extends PinnedGraalPyObject {
        public double obFval;
    }

    private abstract static class PinnedGraalPyUnicodeObject extends PinnedGraalPyObject {
        public long length;
        public long hash;
        public long state;
        public long utf8Length;
        public long utf8;
        public long data;
    }

    private static final class PinnedGraalPyUnicodeObjectRefs extends PinnedGraalPyUnicodeObject {
        /*-
         * Stable states after buffer allocation (data and utf8 are native pointer fields):
         *
         * auxiliaryStorage       data    utf8    Retained buffer owners
         * null                   0       0       none
         * single owner           != 0    0       data
         * single owner           0       != 0    UTF-8
         * UnicodeBufferOwners    != 0    != 0    data and UTF-8
         *
         * Each owner is a pinned long[] or an off-heap NativeStorageReference. A single owner
         * is stored directly; the pointer fields identify its role. The pair is allocated only
         * for the second buffer, and its data/utf8 fields retain owners rather than addresses.
         */
        private Object auxiliaryStorage;

        @TruffleBoundary
        @Override
        long allocateUnicodeData(long byteLength) {
            assert USE_PINNED_NATIVE_COMPANIONS;
            assert PythonContext.get(null).ownsGil();
            if (auxiliaryStorage == null) {
                if (data != 0 || utf8 != 0) {
                    throw invalidUnicodeStorage("no storage but a Unicode buffer pointer is set");
                }
            } else if (isUnicodeBufferStorage(auxiliaryStorage)) {
                if (data != 0 || utf8 == 0) {
                    throw invalidUnicodeStorage("data buffer was allocated more than once or the direct buffer role is invalid");
                }
            } else if (auxiliaryStorage instanceof UnicodeBufferOwners) {
                throw invalidUnicodeStorage("data buffer was allocated more than once");
            } else {
                throw invalidUnicodeStorage("unknown auxiliary storage");
            }
            Object storage = allocateUnicodeBuffer(byteLength);
            auxiliaryStorage = auxiliaryStorage == null ? storage : new UnicodeBufferOwners(storage, auxiliaryStorage);
            data = addressOfUnicodeBuffer(storage);
            return data;
        }

        @TruffleBoundary
        @Override
        long allocateUnicodeUtf8(long byteLength) {
            assert USE_PINNED_NATIVE_COMPANIONS;
            assert PythonContext.get(null).ownsGil();
            if (auxiliaryStorage == null) {
                if (data != 0 || utf8 != 0) {
                    throw invalidUnicodeStorage("no storage but a Unicode buffer pointer is set");
                }
            } else if (isUnicodeBufferStorage(auxiliaryStorage)) {
                if (data == 0 || utf8 != 0) {
                    throw invalidUnicodeStorage("UTF-8 buffer was allocated more than once or the direct buffer role is invalid");
                }
            } else if (auxiliaryStorage instanceof UnicodeBufferOwners) {
                throw invalidUnicodeStorage("UTF-8 buffer was allocated more than once");
            } else {
                throw invalidUnicodeStorage("unknown auxiliary storage");
            }
            Object storage = allocateUnicodeBuffer(byteLength);
            auxiliaryStorage = auxiliaryStorage == null ? storage : new UnicodeBufferOwners(auxiliaryStorage, storage);
            utf8 = addressOfUnicodeBuffer(storage);
            return utf8;
        }

        private Object allocateUnicodeBuffer(long byteLength) {
            int arrayLength = longArrayLength(byteLength);
            try {
                return allocateLongArray(arrayLength);
            } catch (UnsupportedOperationException e) {
                /*
                 * Native Image currently rejects large pinned arrays. Let the allocator decide:
                 * its limit includes the array header and alignment and can be configured when
                 * building the image.
                 */
                return allocateOffHeapUnicodeBuffer(byteLength);
            }
        }

        @TruffleBoundary
        private NativeStorageReference allocateOffHeapUnicodeBuffer(long byteLength) {
            PythonContext context = PythonContext.get(null);
            long pointer = NativeMemory.calloc(byteLength);
            boolean registered = false;
            try {
                /*
                 * Tie the buffer to the companion, which is kept alive while native references
                 * exist. Byte storage needs no element count for cleanup. The existing queue
                 * also frees outstanding allocations when the context is finalized.
                 */
                NativeStorageReference reference = CApiTransitions.registerNativeStorage(context, this, pointer, 0);
                registered = true;
                return reference;
            } finally {
                if (!registered) {
                    NativeMemory.free(pointer);
                }
            }
        }
    }

    private static final class UnicodeBufferOwners {
        private final Object data;
        private final Object utf8;

        private UnicodeBufferOwners(Object data, Object utf8) {
            this.data = data;
            this.utf8 = utf8;
        }
    }

    /**
     * Returns the layout classes whose fields are addressed by native code.
     *
     * <p>The specialized classes intentionally remain private. Native Image reflection registration
     * is performed by {@link CApiNativeImageFeature}, which obtains the
     * classes through this method without exposing them as part of the Java API.
     */
    static Class<?>[] getNativeImageLayoutClasses() {
        return new Class<?>[]{PinnedGraalPyObject.class, PinnedGraalPyVarObject.class, PinnedGraalPyFloatObject.class,
                        PinnedGraalPyUnicodeObject.class, PinnedGraalPyUnicodeObjectRefs.class};
    }

    static PinnedGraalPyObject createPyObject(long initialRefCnt, long obType) {
        PinnedGraalPyObject object = allocate(PinnedGraalPyObject.class);
        initialize(object, initialRefCnt, obType);
        return object;
    }

    private static int longArrayLength(long byteLength) {
        assert byteLength > 0;
        return Math.toIntExact((byteLength - 1) / Long.BYTES + 1);
    }

    private static boolean isUnicodeBufferStorage(Object storage) {
        return storage instanceof long[] || storage instanceof NativeStorageReference;
    }

    private static long addressOfUnicodeBuffer(Object storage) {
        if (storage instanceof long[] array) {
            return addressOfPinnedArray(array);
        }
        return ((NativeStorageReference) storage).getPtr();
    }

    private static RuntimeException invalidUnicodeStorage(String message) {
        CompilerDirectives.transferToInterpreterAndInvalidate();
        return CompilerDirectives.shouldNotReachHere("inconsistent Unicode native storage: " + message);
    }

    static PinnedGraalPyObject createPyFloatObject(long initialRefCnt, long obType, double obFval) {
        PinnedGraalPyFloatObject object = allocate(PinnedGraalPyFloatObject.class);
        initialize(object, initialRefCnt, obType);
        object.obFval = obFval;
        return object;
    }

    static PinnedGraalPyObject createPyUnicodeObject(long initialRefCnt, long obType, long length) {
        PinnedGraalPyUnicodeObjectRefs object = allocate(PinnedGraalPyUnicodeObjectRefs.class);
        initialize(object, initialRefCnt, obType);
        object.length = length;
        object.hash = -1;
        return object;
    }

    static PinnedGraalPyObject createPyUnicodeObjectWithData(long initialRefCnt, long obType, long length, long state, long dataLength) {
        PinnedGraalPyUnicodeObjectRefs object = allocate(PinnedGraalPyUnicodeObjectRefs.class);
        initialize(object, initialRefCnt, obType);
        object.length = length;
        object.hash = -1;
        object.state = state;
        object.data = object.allocateUnicodeData(dataLength);
        return object;
    }

    static PinnedGraalPyObject createPyVarObject(long initialRefCnt, long obType, long obSize, long obItem) {
        PinnedGraalPyVarObject object = allocate(PinnedGraalPyVarObject.class);
        initialize(object, initialRefCnt, obType);
        object.obSize = obSize;
        object.obItem = obItem;
        return object;
    }

    private static void initialize(PinnedGraalPyObject object, long initialRefCnt, long obType) {
        object.obRefcnt = initialRefCnt;
        object.obType = obType;
    }

    /* The native projections consist of consecutive eight-byte slots, starting at ob_refcnt. */
    private static final Projection[] PROJECTIONS = {
                    new Projection(PinnedGraalPyObject.class, CStructs.GraalPyObject,
                                    new FieldProjection("obType", CFields.PyObject__ob_type),
                                    new FieldProjection("handleTableIndex", CFields.GraalPyObject__handle_table_index__i)),
                    new Projection(PinnedGraalPyVarObject.class, CStructs.GraalPyVarObject,
                                    new FieldProjection("obType", CFields.PyObject__ob_type),
                                    new FieldProjection("handleTableIndex", CFields.GraalPyObject__handle_table_index__i),
                                    new FieldProjection("obSize", CFields.GraalPyVarObject__ob_size),
                                    new FieldProjection("obItem", CFields.GraalPyVarObject__ob_item)),
                    new Projection(PinnedGraalPyFloatObject.class, CStructs.GraalPyFloatObject,
                                    new FieldProjection("obType", CFields.PyObject__ob_type),
                                    new FieldProjection("handleTableIndex", CFields.GraalPyObject__handle_table_index__i),
                                    new FieldProjection("obFval", CFields.GraalPyFloatObject__ob_fval)),
                    new Projection(PinnedGraalPyUnicodeObjectRefs.class, CStructs.GraalPyUnicodeObject,
                                    new FieldProjection("obType", CFields.PyObject__ob_type),
                                    new FieldProjection("handleTableIndex", CFields.GraalPyObject__handle_table_index__i),
                                    new FieldProjection("length", CFields.GraalPyUnicodeObject__length),
                                    new FieldProjection("hash", CFields.GraalPyUnicodeObject__hash),
                                    new FieldProjection("state", CFields.GraalPyUnicodeObject__state),
                                    new FieldProjection("utf8Length", CFields.GraalPyUnicodeObject__utf8_length),
                                    new FieldProjection("utf8", CFields.GraalPyUnicodeObject__utf8),
                                    new FieldProjection("data", CFields.GraalPyUnicodeObject__data))
    };

    @TruffleBoundary
    public static int init(PythonContext context) {
        if (!USE_PINNED_NATIVE_COMPANIONS) {
            return -1;
        }
        return Math.toIntExact(context.getUnsafe().objectFieldOffset(layoutField(PinnedGraalPyObject.class, "obRefcnt")));
    }

    /** Check the image's final field offsets, never the build JVM's object layout. */
    @Platforms(Platform.HOSTED_ONLY.class)
    static void verifyLayout(ToLongFunction<Field> fieldOffset) {
        long base = fieldOffset.applyAsLong(layoutField(PinnedGraalPyObject.class, "obRefcnt"));
        if (base < 2 * Long.BYTES || !PInt.isIntRange(base)) {
            throw layoutError("obRefcnt offset is outside the C API offset range: " + base);
        }
        checkOffset("GC prefix gcNext", fieldOffset.applyAsLong(layoutField(PinnedGraalPyObject.class, "gcNext")), base - 2 * Long.BYTES);
        checkOffset("GC prefix gcPrev", fieldOffset.applyAsLong(layoutField(PinnedGraalPyObject.class, "gcPrev")), base - Long.BYTES);
        for (Projection projection : PROJECTIONS) {
            for (int i = 0; i < projection.fields.length; i++) {
                FieldProjection field = projection.fields[i];
                long actual = fieldOffset.applyAsLong(layoutField(projection.layoutClass, field.name));
                checkOffset(projection.cStruct + "." + field.name, actual - base, (i + 1L) * Long.BYTES);
            }
        }
    }

    /** The loaded C library must implement the contract already verified by the image builder. */
    @TruffleBoundary
    public static void verifyNativeLayout() {
        if (!USE_PINNED_NATIVE_COMPANIONS) {
            return;
        }
        checkOffset("PyObject.ob_refcnt", CFields.PyObject__ob_refcnt.offset(), 0);
        checkOffset("PyGC_Head size", CStructs.PyGC_Head.size(), 2 * Long.BYTES);
        for (Projection projection : PROJECTIONS) {
            for (int i = 0; i < projection.fields.length; i++) {
                FieldProjection field = projection.fields[i];
                checkOffset(field.cField.toString(), field.cField.offset(), (i + 1L) * Long.BYTES);
            }
            checkOffset(projection.cStruct + " size", projection.cStruct.size(), (projection.fields.length + 1L) * Long.BYTES);
        }
    }

    private static void checkOffset(String name, long actual, long expected) {
        if (actual != expected) {
            throw layoutError(name + " has offset or size " + actual + ", expected " + expected);
        }
    }

    private static Field layoutField(Class<?> layoutClass, String fieldName) {
        Class<?> current = layoutClass;
        while (current != null) {
            try {
                return current.getDeclaredField(fieldName);
            } catch (NoSuchFieldException e) {
                current = current.getSuperclass();
            }
        }
        throw layoutError("missing field " + layoutClass.getName() + "." + fieldName);
    }

    private static RuntimeException layoutError(String message) {
        return CompilerDirectives.shouldNotReachHere("incompatible pinned native companion layout: " + message);
    }

    private record FieldProjection(String name, CFields cField) {
    }

    private record Projection(Class<?> layoutClass, CStructs cStruct, FieldProjection... fields) {
    }

    static PinnedGraalPyObject createRootListHead() {
        PinnedGraalPyObject head = new PinnedGraalPyObject();
        head.next = head;
        head.prev = head;
        return head;
    }

    void root(PinnedGraalPyObject head) {
        assert next == null && prev == null;
        PinnedGraalPyObject tail = head.prev;
        assert tail.next == head;
        next = head;
        prev = tail;
        tail.next = this;
        head.prev = this;
    }

    void unroot() {
        assert next != null && prev != null;
        // Once unrooted, collection is no longer under our control. Untrack native GC first.
        assert gcNext == 0;
        prev.next = next;
        next.prev = prev;
        prev = null;
        next = null;
    }

    PinnedGraalPyObject firstRoot() {
        return next == this ? null : next;
    }

    boolean isRooted() {
        return next != null;
    }

    boolean isAttached() {
        return managedObject != null;
    }

    boolean isGcTracked() {
        return gcNext != 0;
    }

    long getRefCount() {
        return obRefcnt;
    }

    Object getReferent() {
        return managedObject instanceof TruffleWeakReference<?> weakReference ? weakReference.get() : managedObject;
    }

    void clearReferent() {
        assert !isRooted() && !isGcTracked();
        managedObject = null;
    }

    void setSpecialSingleton(PythonAbstractObject managedObject) {
        assert USE_PINNED_NATIVE_COMPANIONS;
        assert !(managedObject instanceof PythonObject);
        assert CApiContext.isSpecialSingleton(managedObject);
        this.managedObject = managedObject;
    }

    void setManagedObject(PythonObject managedObject) {
        assert USE_PINNED_NATIVE_COMPANIONS;
        managedObject.attachNativeCompanion(this);
        this.managedObject = managedObject;
    }

    void makeStrongReferent() {
        assert USE_PINNED_NATIVE_COMPANIONS;
        if (managedObject instanceof TruffleWeakReference<?> weakReference) {
            managedObject = weakReference.get();
        }
    }

    void makeWeakReferent() {
        assert USE_PINNED_NATIVE_COMPANIONS;
        assert managedObject instanceof PythonAbstractObject;
        managedObject = new TruffleWeakReference<>(managedObject);
    }

    long toTaggedPointer(CApiContext context) {
        assert USE_PINNED_NATIVE_COMPANIONS;
        long pinnedObjectPointer = NativeImagePinningSupport.addressOfPinnedObject(this);
        return HandlePointerConverter.stubToPointer(pinnedObjectPointer + context.obRefcntOffset);
    }

    static PinnedGraalPyObject fromTaggedPointer(CApiContext context, long taggedPointer) {
        assert USE_PINNED_NATIVE_COMPANIONS;
        long objectPointer = HandlePointerConverter.pointerToStub(taggedPointer) - context.obRefcntOffset;
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Loading pinned native companion from 0x%x - %d = 0x%x", taggedPointer, context.obRefcntOffset, objectPointer));
        }
        Object object = NativeImagePinningSupport.objectAtAddress(objectPointer);
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Loaded object '%s'", object));
        }
        return (PinnedGraalPyObject) object;
    }

    static PythonAbstractObject loadManagedObject(CApiContext cApiContext, long taggedPointer) {
        Object wrapper = fromTaggedPointer(cApiContext, taggedPointer).managedObject;
        if (CompilerDirectives.injectBranchProbability(CompilerDirectives.LIKELY_PROBABILITY, wrapper instanceof PythonAbstractObject)) {
            return (PythonAbstractObject) wrapper;
        }
        assert wrapper instanceof TruffleWeakReference<?>;
        return (PythonAbstractObject) ((TruffleWeakReference<?>) wrapper).get();
    }

    @TruffleBoundary
    static boolean verifyRefcount(long pointer, long expectedRefcount) {
        if (!USE_PINNED_NATIVE_COMPANIONS || !HandlePointerConverter.pointsToPyHandleSpace(pointer)) {
            return true;
        }
        return fromTaggedPointer(PythonContext.get(null).getCApiContext(), pointer).obRefcnt == expectedRefcount;
    }

    /**
     * Whether the keep-alive list roots both this companion and its managed referent. An unrooted
     * companion may still hold a strong referent. Conversely, a rooted companion with a weak
     * referent survives native GC cycle breaking without keeping the managed cycle alive.
     */
    boolean isReferentRooted() {
        return isRooted() && managedObject instanceof PythonAbstractObject;
    }
}
