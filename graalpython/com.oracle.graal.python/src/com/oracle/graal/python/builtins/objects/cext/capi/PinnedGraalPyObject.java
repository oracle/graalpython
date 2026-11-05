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

package com.oracle.graal.python.builtins.objects.cext.capi;

import static com.oracle.graal.python.builtins.objects.cext.capi.CApiContext.USE_PINNED_NATIVE_COMPANIONS;

import java.lang.ref.WeakReference;
import java.util.logging.Level;

import org.graalvm.nativeimage.ImageSingletons;
import org.graalvm.nativeimage.impl.PinnedObjectSupport;
import org.graalvm.word.Pointer;
import org.graalvm.word.WordFactory;

import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions;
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

import sun.misc.Unsafe;

public class PinnedGraalPyObject implements CApiNativeStub {

    private static final TruffleLogger LOGGER = CApiContext.getLogger(PinnedGraalPyObject.class);

    /*
     * NOTE: all fields must be registered for reflective access since some of them are not accessed
     * from Java and may be removed which results in an incompatible layout.
     */
    public Object managedObject;
    public PinnedGraalPyObject next;
    public PinnedGraalPyObject prev;
    public long gcNext;
    public long gcPrev;
    public long obRefcnt;
    public long obType;
    public long handleTableIndex; /* unused */

    public long allocateUnicodeData(long byteLength) {
        throw CompilerDirectives.shouldNotReachHere("Unicode data requested from a non-Unicode native companion");
    }

    public long allocateUnicodeUtf8(long byteLength) {
        throw CompilerDirectives.shouldNotReachHere("UTF-8 data requested from a non-Unicode native companion");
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
        public long allocateUnicodeData(long byteLength) {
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
        public long allocateUnicodeUtf8(long byteLength) {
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
     * is performed by {@link com.oracle.graal.python.runtime.PythonCryptoFeature}, which obtains the
     * classes through this method without exposing them as part of the Java API.
     */
    public static Class<?>[] getNativeImageLayoutClasses() {
        return new Class<?>[]{PinnedGraalPyObject.class, PinnedGraalPyVarObject.class, PinnedGraalPyFloatObject.class,
                        PinnedGraalPyUnicodeObject.class, PinnedGraalPyUnicodeObjectRefs.class};
    }

    public static PinnedGraalPyObject createPyObject(long initialRefCnt, long obType) {
        checkPinnedAllocation();
        PinnedGraalPyObject object = allocate(PinnedGraalPyObject.class);
        object.obRefcnt = initialRefCnt;
        object.obType = obType;
        return object;
    }

    @TruffleBoundary
    private static <T> T allocate(Class<T> clazz) {
        try {
            return ImageSingletons.lookup(PinnedObjectSupport.class).allocateInstance(clazz);
        } catch (InstantiationException e) {
            throw CompilerDirectives.shouldNotReachHere(e);
        }
    }

    private static long[] allocateLongArray(int n) {
        return (long[]) ImageSingletons.lookup(PinnedObjectSupport.class).newArray(long.class, n);
    }

    private static void checkPinnedAllocation() {
        if (!USE_PINNED_NATIVE_COMPANIONS) {
            throw CompilerDirectives.shouldNotReachHere("Pinned native companions are not enabled");
        }
    }

    private static int longArrayLength(long byteLength) {
        assert byteLength > 0;
        return Math.toIntExact((byteLength - 1) / Long.BYTES + 1);
    }

    private static long addressOfPinnedArray(long[] array) {
        return ImageSingletons.lookup(PinnedObjectSupport.class).addressOfPinnedArrayElement(array, 0).rawValue();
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
        return CompilerDirectives.shouldNotReachHere("inconsistent Unicode native storage: " + message);
    }

    public static PinnedGraalPyObject createPyFloatObject(long initialRefCnt, long obType, double obFval) {
        checkPinnedAllocation();
        PinnedGraalPyFloatObject object = allocate(PinnedGraalPyFloatObject.class);
        object.obRefcnt = initialRefCnt;
        object.obType = obType;
        object.obFval = obFval;
        return object;
    }

    public static PinnedGraalPyObject createPyUnicodeObject(long initialRefCnt, long obType, long length) {
        checkPinnedAllocation();
        PinnedGraalPyUnicodeObjectRefs object = allocate(PinnedGraalPyUnicodeObjectRefs.class);
        object.obRefcnt = initialRefCnt;
        object.obType = obType;
        object.length = length;
        object.hash = -1;
        return object;
    }

    public static PinnedGraalPyObject createPyUnicodeObjectWithData(long initialRefCnt, long obType, long length, long state, long dataLength) {
        checkPinnedAllocation();
        PinnedGraalPyUnicodeObjectRefs object = allocate(PinnedGraalPyUnicodeObjectRefs.class);
        object.obRefcnt = initialRefCnt;
        object.obType = obType;
        object.length = length;
        object.hash = -1;
        object.state = state;
        object.data = object.allocateUnicodeData(dataLength);
        return object;
    }

    public static PinnedGraalPyObject createPyVarObject(long initialRefCnt, long obType, long obSize, long obItem) {
        checkPinnedAllocation();
        PinnedGraalPyVarObject object = allocate(PinnedGraalPyVarObject.class);
        object.obRefcnt = initialRefCnt;
        object.obType = obType;
        object.obSize = obSize;
        object.obItem = obItem;
        return object;
    }

    @TruffleBoundary
    public static int init(PythonContext context) {
        if (!USE_PINNED_NATIVE_COMPANIONS) {
            return -1;
        }

        Unsafe unsafe = context.getUnsafe();
        try {
            return (int) fieldOffset(unsafe, PinnedGraalPyObject.class, "obRefcnt");
        } catch (NoSuchFieldException e) {
            throw layoutError("missing base layout field", e);
        }
    }

    @TruffleBoundary
    public static void verify(PythonContext context) {
        if (!USE_PINNED_NATIVE_COMPANIONS) {
            return;
        }

        Unsafe unsafe = context.getUnsafe();
        long obRefcntOffset = context.getCApiContext().obRefcntOffset;
        try {
            checkRelativeField(unsafe, PinnedGraalPyObject.class, "obRefcnt", obRefcntOffset, CFields.PyObject__ob_refcnt.offset(), "base object");
            checkField(unsafe, PinnedGraalPyObject.class, "gcNext", obRefcntOffset - CStructs.PyGC_Head.size(), "GC prefix");
            checkField(unsafe, PinnedGraalPyObject.class, "gcPrev", obRefcntOffset - Long.BYTES, "GC prefix");

            checkProjection(unsafe, obRefcntOffset, PinnedGraalPyObject.class, CStructs.GraalPyObject, "base object",
                            new FieldProjection("obType", CFields.PyObject__ob_type.offset()),
                            new FieldProjection("handleTableIndex", CFields.GraalPyObject__handle_table_index__i.offset()));
            checkProjection(unsafe, obRefcntOffset, PinnedGraalPyVarObject.class, CStructs.GraalPyVarObject, "variable object",
                            new FieldProjection("obType", CFields.PyObject__ob_type.offset()),
                            new FieldProjection("handleTableIndex", CFields.GraalPyObject__handle_table_index__i.offset()),
                            new FieldProjection("obSize", CFields.GraalPyVarObject__ob_size.offset()),
                            new FieldProjection("obItem", CFields.GraalPyVarObject__ob_item.offset()));
            checkProjection(unsafe, obRefcntOffset, PinnedGraalPyFloatObject.class, CStructs.GraalPyFloatObject, "float object",
                            new FieldProjection("obType", CFields.PyObject__ob_type.offset()),
                            new FieldProjection("handleTableIndex", CFields.GraalPyObject__handle_table_index__i.offset()),
                            new FieldProjection("obFval", CFields.GraalPyFloatObject__ob_fval.offset()));
            checkProjection(unsafe, obRefcntOffset, PinnedGraalPyUnicodeObject.class, CStructs.GraalPyUnicodeObject, "Unicode object",
                            new FieldProjection("obType", CFields.PyObject__ob_type.offset()),
                            new FieldProjection("handleTableIndex", CFields.GraalPyObject__handle_table_index__i.offset()),
                            new FieldProjection("length", CFields.GraalPyUnicodeObject__length.offset()),
                            new FieldProjection("hash", CFields.GraalPyUnicodeObject__hash.offset()),
                            new FieldProjection("state", CFields.GraalPyUnicodeObject__state.offset()),
                            new FieldProjection("utf8Length", CFields.GraalPyUnicodeObject__utf8_length.offset()),
                            new FieldProjection("utf8", CFields.GraalPyUnicodeObject__utf8.offset()),
                            new FieldProjection("data", CFields.GraalPyUnicodeObject__data.offset()));
        } catch (NoSuchFieldException e) {
            throw layoutError("missing layout field", e);
        }
        if (!PInt.isIntRange(obRefcntOffset)) {
            throw layoutError("obRefcnt offset is outside the C API offset range: " + obRefcntOffset, null);
        }
    }

    private static void checkProjection(Unsafe unsafe, long obRefcntOffset, Class<?> layoutClass, CStructs cStruct, String name,
                    FieldProjection... fields) throws NoSuchFieldException {
        long previous = 0;
        for (FieldProjection projection : fields) {
            long actual = fieldOffset(unsafe, layoutClass, projection.name);
            if (actual - obRefcntOffset != projection.expectedOffset) {
                throw layoutError(name + " field " + projection.name + " has offset " + (actual - obRefcntOffset) +
                                ", expected " + projection.expectedOffset, null);
            }
            if (actual < obRefcntOffset || (previous != 0 && actual != previous + Long.BYTES)) {
                throw layoutError(name + " field " + projection.name + " is not in the expected contiguous order", null);
            }
            previous = actual;
        }

        long last = obRefcntOffset + cStruct.size() - Long.BYTES;
        if (previous != last) {
            throw layoutError(name + " last field ends at offset " + (previous - obRefcntOffset + Long.BYTES) +
                            ", expected C structure size " + cStruct.size(), null);
        }
    }

    private static void checkField(Unsafe unsafe, Class<?> layoutClass, String fieldName, long expectedOffset, String projection) throws NoSuchFieldException {
        long actual = fieldOffset(unsafe, layoutClass, fieldName);
        if (actual != expectedOffset) {
            throw layoutError(projection + " field " + fieldName + " has offset " + actual + ", expected " + expectedOffset, null);
        }
    }

    private static void checkRelativeField(Unsafe unsafe, Class<?> layoutClass, String fieldName, long baseOffset, long expectedOffset, String projection) throws NoSuchFieldException {
        long actual = fieldOffset(unsafe, layoutClass, fieldName);
        if (actual - baseOffset != expectedOffset) {
            throw layoutError(projection + " field " + fieldName + " has offset " + (actual - baseOffset) + ", expected " + expectedOffset, null);
        }
    }

    private static long fieldOffset(Unsafe unsafe, Class<?> layoutClass, String fieldName) throws NoSuchFieldException {
        Class<?> current = layoutClass;
        while (current != null) {
            try {
                return unsafe.objectFieldOffset(current.getDeclaredField(fieldName));
            } catch (NoSuchFieldException e) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchFieldException(layoutClass.getName() + "." + fieldName);
    }

    private static RuntimeException layoutError(String message, Throwable cause) {
        if (cause == null) {
            return CompilerDirectives.shouldNotReachHere("incompatible pinned native companion layout: " + message);
        }
        return CompilerDirectives.shouldNotReachHere("incompatible pinned native companion layout: " + message, cause);
    }

    private record FieldProjection(String name, long expectedOffset) {
    }

    public void setSpecialSingleton(PythonAbstractObject managedObject) {
        assert USE_PINNED_NATIVE_COMPANIONS;
        assert !(managedObject instanceof PythonObject);
        assert CApiContext.isSpecialSingleton(managedObject);
        this.managedObject = managedObject;
    }

    public void setManagedObject(PythonObject managedObject) {
        assert USE_PINNED_NATIVE_COMPANIONS;
        managedObject.nativeCompanion = this;
        this.managedObject = managedObject;
    }

    public void makeStrongReferent() {
        assert USE_PINNED_NATIVE_COMPANIONS;
        if (managedObject instanceof WeakReference<?> weakReference) {
            managedObject = weakReference.get();
        }
    }

    public void makeWeakReferent() {
        assert USE_PINNED_NATIVE_COMPANIONS;
        assert managedObject instanceof PythonAbstractObject;
        managedObject = new WeakReference<>(managedObject);
    }

    public long pinnedGraalPyObjectToTaggedPointer(CApiContext context) {
        assert USE_PINNED_NATIVE_COMPANIONS;
        long pinnedObjectPointer = ImageSingletons.lookup(PinnedObjectSupport.class).addressOfPinnedObject(this).rawValue();
        return HandlePointerConverter.stubToPointer(pinnedObjectPointer + context.obRefcntOffset);
    }

    public static PinnedGraalPyObject fromTaggedPointer(CApiContext context, long taggedPointer) {
        assert USE_PINNED_NATIVE_COMPANIONS;
        Pointer pointerToObRefcnt = WordFactory.pointer(HandlePointerConverter.pointerToStub(taggedPointer));
        Pointer objectPointer = pointerToObRefcnt.subtract(context.obRefcntOffset);
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Loading pinned native companion from 0x%x - %d = 0x%x", taggedPointer, context.obRefcntOffset, objectPointer.rawValue()));
        }
        Object object = objectPointer.toObject();
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Loaded object '%s'", object));
        }
        return (PinnedGraalPyObject) object;
    }

    public static PythonAbstractObject loadManagedObject(CApiContext cApiContext, long taggedPointer) {
        Object wrapper = fromTaggedPointer(cApiContext, taggedPointer).managedObject;
        if (CompilerDirectives.injectBranchProbability(CompilerDirectives.LIKELY_PROBABILITY, wrapper instanceof PythonAbstractObject)) {
            return (PythonAbstractObject) wrapper;
        }
        assert wrapper instanceof WeakReference<?>;
        return (PythonAbstractObject) ((WeakReference<?>) wrapper).get();
    }

    @TruffleBoundary
    public static boolean verifyRefcount(long pointer, long expectedRefcount) {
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
    public boolean isReferentRooted() {
        return next != null && managedObject instanceof PythonAbstractObject;
    }
}
