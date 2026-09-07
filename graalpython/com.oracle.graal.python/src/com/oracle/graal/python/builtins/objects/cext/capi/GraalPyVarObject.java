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

import java.lang.ref.WeakReference;
import java.util.logging.Level;

import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.CApiNativeStub;
import org.graalvm.nativeimage.ImageInfo;
import org.graalvm.nativeimage.PinnedObject;
import org.graalvm.word.Pointer;
import org.graalvm.word.WordFactory;

import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructs;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonContext.CApiState;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.TruffleLogger;

import sun.misc.Unsafe;

public final class GraalPyVarObject implements CApiNativeStub {

    private static final TruffleLogger LOGGER = CApiContext.getLogger(GraalPyVarObject.class);

    /*
     * NOTE: all fields must be registered for reflective access since some of them are not accessed
     * from Java and may be removed which results in an incompatible layout.
     */
    public Object managedObject;
    public long[] jdata; /* unicode-only: ref to pinned unicode data array */
    public long[] jutf8; /* unicode-only: ref to pinned UTF-8 data array */
    public GraalPyVarObject next;
    public GraalPyVarObject prev;
    public long gcNext;
    public long gcPrev;
    public long obRefcnt;
    public long obType;
    public long handleTableIndex; /* unused */
    public long obSize; /* unicode: length */
    public long obItem; /* unicode: hash */
    public long state; /* unicode-only */
    public long utf8Length; /* unicode-only */
    public long utf8; /* unicode-only */
    public long data; /* unicode-only */

// public GraalPyVarObject(long gcNext, long gcPrev, long obRefcnt, long obType, long hti, long
// obSize, long obItem) {
// if (!ImageInfo.inImageRuntimeCode()) {
// throw CompilerDirectives.shouldNotReachHere("GraalPyVarObject is only for usage on Native
// Image");
// }
// this.gcNext = gcNext;
// this.gcPrev = gcPrev;
// this.obRefcnt = obRefcnt;
// this.obType = obType;
// this.handleTableIndex = hti;
// this.obSize = obSize;
// this.obItem = obItem;
// }

    public static GraalPyVarObject createPyObject(long initialRefCnt, long obType) {
        if (!ImageInfo.inImageRuntimeCode()) {
            throw CompilerDirectives.shouldNotReachHere("GraalPyVarObject is only for usage on Native Image");
        }
        Object allocate = allocate(GraalPyVarObject.class);
        if (allocate instanceof GraalPyVarObject graalPyVarObject) {
            graalPyVarObject.obRefcnt = initialRefCnt;
            graalPyVarObject.obType = obType;
            return graalPyVarObject;
        }
        CompilerDirectives.transferToInterpreterAndInvalidate();
        throw CompilerDirectives.shouldNotReachHere("expected " + GraalPyVarObject.class.getName() + " but was " + allocate.getClass().getName());
    }

    @TruffleBoundary(allowInlining = true)
    private static <T> T allocate(Class<T> clazz) {
        try {
            return PinnedObject.allocateInstance(clazz);
        } catch (InstantiationException e) {
            throw CompilerDirectives.shouldNotReachHere();
        }
    }

    @TruffleBoundary(allowInlining = true)
    private static long[] allocateLongArray(int n) {
        try {
            return (long[]) PinnedObject.allocateArray(long.class, n);
        } catch (InstantiationException e) {
            throw CompilerDirectives.shouldNotReachHere();
        }
    }

    private static int longArrayLength(long byteLength) {
        assert byteLength > 0;
        return Math.toIntExact((byteLength - 1) / Long.BYTES + 1);
    }

    private static long addressOfPinnedArray(long[] array) {
        return PinnedObject.addressOfPinnedArrayElement(array, 0).rawValue();
    }

    @TruffleBoundary
    public long allocateUnicodeData(long byteLength) {
        assert ImageInfo.inImageRuntimeCode();
        assert jdata == null;
        jdata = allocateLongArray(longArrayLength(byteLength));
        return addressOfPinnedArray(jdata);
    }

    @TruffleBoundary
    public long allocateUnicodeUtf8(long byteLength) {
        assert ImageInfo.inImageRuntimeCode();
        assert jutf8 == null;
        jutf8 = allocateLongArray(longArrayLength(byteLength));
        return addressOfPinnedArray(jutf8);
    }

    @TruffleBoundary
    public static GraalPyVarObject createPyFloatObject(long initialRefCnt, long obType, double obFval) {
        if (!ImageInfo.inImageRuntimeCode()) {
            throw CompilerDirectives.shouldNotReachHere("GraalPyVarObject is only for usage on Native Image");
        }
        Object allocate = allocate(GraalPyVarObject.class);
        if (allocate instanceof GraalPyVarObject graalPyVarObject) {
            graalPyVarObject.obRefcnt = initialRefCnt;
            graalPyVarObject.obType = obType;
            graalPyVarObject.obSize = Double.doubleToRawLongBits(obFval);
            return graalPyVarObject;
        }
        CompilerDirectives.transferToInterpreterAndInvalidate();
        throw CompilerDirectives.shouldNotReachHere("expected " + GraalPyVarObject.class.getName() + " but was " + allocate.getClass().getName());
    }

    @TruffleBoundary
    public static GraalPyVarObject createPyUnicodeObject(long initialRefCnt, long obType, long length) {
        if (!ImageInfo.inImageRuntimeCode()) {
            throw CompilerDirectives.shouldNotReachHere("GraalPyVarObject is only for usage on Native Image");
        }
        Object allocate = allocate(GraalPyVarObject.class);
        if (allocate instanceof GraalPyVarObject graalPyVarObject) {
            graalPyVarObject.obRefcnt = initialRefCnt;
            graalPyVarObject.obType = obType;
            graalPyVarObject.obSize = length;
            graalPyVarObject.obItem = -1; // hash
            return graalPyVarObject;
        }
        CompilerDirectives.transferToInterpreterAndInvalidate();
        throw CompilerDirectives.shouldNotReachHere("expected " + GraalPyVarObject.class.getName() + " but was " + allocate.getClass().getName());
    }

    @TruffleBoundary
    public static GraalPyVarObject createPyUnicodeObjectWithData(long initialRefCnt, long obType, long length, long state, long dataLength) {
        if (!ImageInfo.inImageRuntimeCode()) {
            throw CompilerDirectives.shouldNotReachHere("GraalPyVarObject is only for usage on Native Image");
        }
        Object allocate = allocate(GraalPyVarObject.class);
        if (allocate instanceof GraalPyVarObject graalPyVarObject) {
            graalPyVarObject.obRefcnt = initialRefCnt;
            graalPyVarObject.obType = obType;
            graalPyVarObject.obSize = length;
            graalPyVarObject.obItem = -1; // hash
            graalPyVarObject.state = state;
            graalPyVarObject.data = graalPyVarObject.allocateUnicodeData(dataLength);
            return graalPyVarObject;
        }
        CompilerDirectives.transferToInterpreterAndInvalidate();
        throw CompilerDirectives.shouldNotReachHere("expected " + GraalPyVarObject.class.getName() + " but was " + allocate.getClass().getName());
    }

    @TruffleBoundary
    public static GraalPyVarObject createPyVarObject(long initialRefCnt, long obType, long obSize, long obItem) {
        if (!ImageInfo.inImageRuntimeCode()) {
            throw CompilerDirectives.shouldNotReachHere("GraalPyVarObject is only for usage on Native Image");
        }
        Object allocate = allocate(GraalPyVarObject.class);
        if (allocate instanceof GraalPyVarObject graalPyVarObject) {
            graalPyVarObject.obRefcnt = initialRefCnt;
            graalPyVarObject.obType = obType;
            graalPyVarObject.obSize = obSize;
            graalPyVarObject.obItem = obItem;
            return graalPyVarObject;
        }
        CompilerDirectives.transferToInterpreterAndInvalidate();
        throw CompilerDirectives.shouldNotReachHere("expected " + GraalPyVarObject.class.getName() + " but was " + allocate.getClass().getName());
    }

    @TruffleBoundary
    public static int init(PythonContext context) {

        if (ImageInfo.inImageCode()) {

            /*-
             *        PyGC_Head --> +----------------------------------+ +----------------------+ <-- Pod
             *                      |            0: _gc_next           | |  0: gcNext           |
             *                      |            8: _gc_prev           | |  8: gcPrev           |
             *    GraalPyObject --> +----------------------------------+ | -                    |
             *                      | preSize +  0: ob_refcnt          | | 16: obRefcnt         |
             *                      | preSize +  8: ob_type            | | 32: obType           |
             *                      | preSize + 16: handle_table_index | | 40: handleTableIndex |
             * GraalPyVarObject --> +--------------------------------- + | -                    |
             *                      | preSize + 24: ob_size            | | 48: obSize           |
             *                      | preSize + 32: ob_item            | | 56: obItem           |
             *                      +----------------------------------+ +-----------------------
             *
             * preSize = sizeof(PyGC_Head) = 16
             */

            Unsafe unsafe = context.getUnsafe();
            try {
                long gcNextOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("gcNext"));
                long gcPrevOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("gcPrev"));
                long obRefcntOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("obRefcnt"));
                long obTypeOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("obType"));
                long handleTableIndexOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("handleTableIndex"));
                long obSizeOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("obSize"));
                long obItemOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("obItem"));
                long stateOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("state"));
                long utf8LengthOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("utf8Length"));
                long utf8Offset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("utf8"));
                long dataOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("data"));

                assert gcNextOffset + 8 == gcPrevOffset;
                assert gcPrevOffset + 8 == obRefcntOffset;
                assert obRefcntOffset + 8 == obTypeOffset;
                assert obTypeOffset + 8 == handleTableIndexOffset;
                assert handleTableIndexOffset + 8 == obSizeOffset;
                assert obSizeOffset + 8 == obItemOffset;
                assert obItemOffset + 8 == stateOffset;
                assert stateOffset + 8 == utf8LengthOffset;
                assert utf8LengthOffset + 8 == utf8Offset;
                assert utf8Offset + 8 == dataOffset;

                if (!PInt.isIntRange(obRefcntOffset)) {
                    throw CompilerDirectives.shouldNotReachHere();
                }
                return (int) obRefcntOffset;
            } catch (NoSuchFieldException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }
        return -1;
    }

    @TruffleBoundary
    public static void verify() {
        if (!ImageInfo.inImageRuntimeCode()) {
            return;
        }

        assert PythonContext.get(null).getCApiState() == CApiState.INITIALIZED;
        int preSize = CStructs.PyGC_Head.size();
        int requiredSize = CStructs.GraalPyVarObject.size() + preSize;
        int requiredLongFields = requiredSize / Long.BYTES;
        assert requiredLongFields <= 7;

        Unsafe unsafe = PythonContext.get(null).getUnsafe();
        try {
            long gcNextOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("gcNext"));
            long gcPrevOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("gcPrev"));
            long obRefcntOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("obRefcnt"));
            long obTypeOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("obType"));
            long handleTableIndexOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("handleTableIndex"));
            long obSizeOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("obSize"));
            long obItemOffset = unsafe.objectFieldOffset(GraalPyVarObject.class.getField("obItem"));

            long base = PythonContext.get(null).getCApiContext().obRefcntOffset;
            assert obRefcntOffset - base == CFields.PyObject__ob_refcnt.offset();
            assert obTypeOffset - base == CFields.PyObject__ob_type.offset();
            assert obSizeOffset - base == CFields.GraalPyVarObject__ob_size.offset();
            assert obItemOffset - base == CFields.GraalPyVarObject__ob_item.offset();

            assert gcNextOffset + 8 == gcPrevOffset;
            assert gcPrevOffset + 8 == obRefcntOffset;
            assert obRefcntOffset + 8 == obTypeOffset;
            assert obTypeOffset + 8 == handleTableIndexOffset;
            assert handleTableIndexOffset + 8 == obSizeOffset;
            assert obSizeOffset + 8 == obItemOffset;
        } catch (NoSuchFieldException e) {
            throw CompilerDirectives.shouldNotReachHere(e);
        }
    }

    public void setSpecialSingleton(PythonAbstractObject managedObject) {
        assert ImageInfo.inImageRuntimeCode();
        assert !(managedObject instanceof PythonObject);
        assert CApiContext.isSpecialSingleton(managedObject);
        this.managedObject = managedObject;
    }

    public void setManagedObject(PythonObject managedObject) {
        assert ImageInfo.inImageRuntimeCode();
        managedObject.nativeCompanion = this;
        this.managedObject = managedObject;
    }

    public void makeStrongReferent() {
        assert ImageInfo.inImageRuntimeCode();
        if (managedObject instanceof WeakReference<?> weakReference) {
            managedObject = weakReference.get();
        }
    }

    public void makeWeakReferent() {
        assert ImageInfo.inImageRuntimeCode();
        assert managedObject instanceof PythonAbstractObject;
        managedObject = new WeakReference<>(managedObject);
    }

    @TruffleBoundary(allowInlining = true)
    public long graalPyVarObjectToTaggedPointer(CApiContext context) {
        assert ImageInfo.inImageRuntimeCode();
        long pinnedObjectPointer = PinnedObject.addressOfPinnedObject(this).rawValue();
        return HandlePointerConverter.stubToPointer(pinnedObjectPointer + context.obRefcntOffset);
    }

    public static GraalPyVarObject fromTaggedPointer(CApiContext context, long taggedPointer) {
        assert ImageInfo.inImageRuntimeCode();
        Pointer pointerToObRefcnt = WordFactory.pointer(HandlePointerConverter.pointerToStub(taggedPointer));
        Pointer objectPointer = pointerToObRefcnt.subtract(context.obRefcntOffset);
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Loading GraalPyVarObject from 0x%x - %d = 0x%x", taggedPointer, context.obRefcntOffset, objectPointer.rawValue()));
        }
        Object object = objectPointer.toObject();
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(PythonUtils.formatJString("Loaded object '%s'", object));
        }
        return (GraalPyVarObject) object;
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
        if (!ImageInfo.inImageRuntimeCode() || !HandlePointerConverter.pointsToPyHandleSpace(pointer)) {
            return true;
        }
        return fromTaggedPointer(PythonContext.get(null).getCApiContext(), pointer).obRefcnt == expectedRefcount;
    }

    public boolean isStrongReference() {
        /*
         * If the native companion object has a handle table index, it was put into the keep-alive
         * list which means that the native companion object is held alive in a global list and
         * therefore also keeps the Python object alive.
         */
        return next != null && managedObject instanceof PythonAbstractObject;
    }
}
