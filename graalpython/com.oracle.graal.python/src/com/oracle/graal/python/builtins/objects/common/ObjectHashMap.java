/*
 * Copyright (c) 2020, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.objects.common;

import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.truffle.api.CompilerDirectives.SLOWPATH_PROBABILITY;

import java.util.Arrays;

import com.oracle.graal.python.builtins.objects.common.ObjectHashMapFactory.PutNodeGen;
import com.oracle.graal.python.builtins.objects.common.PHashingCollection.StorageChangedException;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.lib.PyObjectRichCompareBool;
import com.oracle.graal.python.runtime.sequence.storage.ObjectSequenceStorage;
import com.oracle.graal.python.util.ArrayBuilder;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.TruffleSafepoint;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.profiles.InlinedCountingConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

/**
 * Generic dictionary/set backing storage implementation.
 * <p>
 * The basic algorithm is hash table with open addressing for collision resolution. For that we need
 * to have a fixed order of indexes to probe if collision happens. Simple implementations use linear
 * search (+/-1) from the bucket where the collision happened. We use the same more advanced scheme
 * as PyPy/CPython. It relies on the fact that the recurrence
 *
 * <code>
 * j = ((5*j) + 1) mod N^2
 * </code>
 * <p>
 * generates all numbers from 0 to (N^2)-1, but not in linear order, i.e., for j=1, N=3, we get: 1 6
 * 7 4 5 2 3 0. In our case we set j to the index of the bucket that has the collision. To make this
 * scheme also dependent on the higher bits of the hash, we use this formula (also like CPython):
 *
 * <code>
 * perturb >>= PERTURB_SHIFT
 * j = ((5*j) + perturb + 1) mod N^2
 * </code>
 * <p>
 * Which is not guaranteed to generate numbers from 0 to (N^2)-1 in general, but when the perturb
 * value is shifted often enough, it becomes 0, and then we're effectively using the original
 * version of the recurrence that does guarantee that.
 * <p>
 * Additionally, we use the same trick as PyPy/CPython: there is one sparse array, which is the
 * actual hash table, but it does not contain the entries, it contains indices into compact arrays
 * with hashes and keys and values. This not only should be memory efficient and cache friendly, but
 * it preserves the insertion order, which is a requirement.
 * <p>
 * On top of the PyPy/CPython design: we use the highest bit in the indices stored in the sparse
 * array to indicate whether given bucket participates in some collisions chain. When searching
 * through a collision chain, we can stop at items that do not have this bit set. The practical
 * implications of this is that for close to full maps, lookups of items that are not present in the
 * map are faster, because we can terminate the collisions chain chasing earlier.
 * <p>
 * Like CPython, every new entry consumes insertion budget, even if it reuses a dummy bucket.
 * Popping an entry makes its dense slot available again but does not restore that budget.
 * Rebuilding when the budget runs out clears dummy buckets left by repeated insertions and removals.
 * <p>
 * Areas for future improvements:
 * <ul>
 * <li>New strategy for long keys where the hashes array is used to store the keys, and the
 * keysAndValues array will store just values. Can be implemented by extending this class and
 * overriding few methods.</li>
 * <li>Flag that indicates that the hash-map is used as a storage for a set, so all values are
 * {@code None} and there is no need to allocate space for values in the keysAndValues array.</li>
 * </ul>
 */
public class ObjectHashMap extends HashingStorage {
    private static final int TIGHT_ENTRY_CAPACITY_LIMIT = 8;

    static final int INDEX_BYTE_SIZE_CACHE_LIMIT = 3;

    /**
     * Every hash map will preallocate at least this many buckets (and corresponding # of slots for
     * the real items).
     */
    private static final int INITIAL_INDICES_SIZE = 4;

    /**
     * We limit the max size of preallocated hash maps. See the comment in the ctor.
     */
    private static final int MAX_PREALLOCATED_INDICES_SIZE = 1 << 20;

    /**
     * Indices that participate in a collision chain are marked with the sign bit in the logical
     * representation. The physical storage may use a narrower primitive array.
     */
    private static final int COLLISION_MASK = 1 << 31;
    private static final int BYTE_COLLISION_MASK = 1 << 7;
    private static final int SHORT_COLLISION_MASK = 1 << 15;
    private static final int BYTE_COLLISION_SHIFT = 24;
    private static final int SHORT_COLLISION_SHIFT = 16;
    private static final int INT_COLLISION_SHIFT = 0;

    /**
     * Sparse table indices use 0 and 1 as reserved markers and store real compact-array indices as
     * {@code index + INDEX_OFFSET}. The collision bit is kept separately.
     */
    private static final int EMPTY_INDEX = 0;
    private static final int DUMMY_INDEX = 1;
    // Free-threaded CPython leaves dummies in place for lock-free lookups.
    private static final boolean FREE_THREADING = false;
    private static final int INDEX_OFFSET = 2;
    private static final int MAX_BYTE_INDEX = (BYTE_COLLISION_MASK - 1) - INDEX_OFFSET;
    private static final int MAX_SHORT_INDEX = (SHORT_COLLISION_MASK - 1) - INDEX_OFFSET;

    private static void markCollision(byte[] metadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, int compactIndex) {
        int index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
        assert index != EMPTY_INDEX;
        if (index != DUMMY_INDEX) {
            setIndex(metadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex, index | COLLISION_MASK);
        }
    }

    private static boolean isCollision(int index) {
        return (index & COLLISION_MASK) != 0;
    }

    private static int unwrapIndex(int value) {
        return (value & ~COLLISION_MASK) - INDEX_OFFSET;
    }

    private static final long PERTURB_SHIFT = 5;
    // It takes at most this many >>> shifts to turn any long into 0
    private static final int PERTURB_SHIFTS_COUT = 13;

    // Packed metadata: hashes first, then sparse indices.
    private final byte[] metadata;

    // Compact array with the actual dict items:
    final Object[] keysAndValues;

    // How many real items are in the dict
    int size;
    // Exclusive upper bound for scans and the next insertion slot. Popping trims the dense tail
    // without reclaiming its sparse buckets.
    int entryEnd;
    // Number of entries inserted into this generation, including insertions that reused dummies.
    // This bounds the number of used sparse buckets and is never decremented by removal.
    private int insertions;

    public ObjectHashMap(int capacity) {
        this(capacity, false);
    }

    protected ObjectHashMap(int capacity, boolean forRebuild) {
        int allocateSize;
        int entryCapacity;
        if (capacity <= 0) {
            allocateSize = INITIAL_INDICES_SIZE;
            entryCapacity = getUsableSize(allocateSize);
        } else {
            if (!forRebuild && capacity > getUsableSize(MAX_PREALLOCATED_INDICES_SIZE)) {
                // This oddity is here because in some cases we are asked to allocate very large
                // dict in a situation where CPython (probably) does not preallocate at all and
                // fails later during the actual insertion on something unrelated before it can
                // reach the memory limit. We'd fail on the memory limit earlier -> difference in
                // behavior, so we take it easy if the requested size is too large. Maybe we should
                // rather revisit all such callsites instead of fixing this here...
                allocateSize = MAX_PREALLOCATED_INDICES_SIZE;
                entryCapacity = getUsableSize(allocateSize);
            } else {
                allocateSize = getMinBucketsCount(capacity);
                entryCapacity = getRequestedEntryCapacity(capacity, allocateSize);
            }
        }
        ensureArraySizesFit(allocateSize, entryCapacity);
        metadata = createMetadata(allocateSize, entryCapacity);
        keysAndValues = new Object[entryCapacity * 2];
    }

    public ObjectHashMap() {
        // Note: there is no point in null values/keys, we should use empty storage for such cases,
        // this map will almost certainly have some actual elements
        this(0);
    }

    /**
     * Takes ownership of an alternating string key/value array and builds its hash index. Duplicate
     * keys are compacted in place, retaining the first key and the last value.
     */
    protected ObjectHashMap(Object[] entries, int entryCount, TruffleString.HashCodeNode hashCodeNode, TruffleString.EqualNode equalNode) {
        assert (entries.length & 1) == 0 && entries.length > 0;
        assert entryCount >= 0 && entryCount <= entries.length / 2;
        int entryCapacity = entries.length / 2;
        int bucketsCount = getMinBucketsCount(entryCapacity);
        ensureArraySizesFit(bucketsCount, entryCapacity);
        keysAndValues = entries;
        metadata = createMetadata(bucketsCount, entryCapacity);
        int indexByteSize = getIndexByteSize(entryCapacity);
        int indicesOffset = getIndicesOffset(entryCapacity);
        int collisionMask = getPhysicalCollisionMaskForIndexByteSize(indexByteSize);
        for (int i = 0; i < entryCount; i++) {
            TruffleString key = (TruffleString) entries[i * 2];
            Object value = entries[i * 2 + 1];
            long hash = PyObjectHashNode.hash(key, hashCodeNode);
            int bucket = getIndex(bucketsCount, hash);
            long perturb = hash;
            while (true) {
                int index = getIndex(metadata, indicesOffset, indexByteSize, bucket);
                if (index == EMPTY_INDEX) {
                    setIndex(metadata, indicesOffset, indexByteSize, collisionMask, bucket, size + INDEX_OFFSET);
                    entries[size * 2] = key;
                    entries[size * 2 + 1] = value;
                    setHash(metadata, size, hash);
                    size++;
                    break;
                }
                int existingIndex = unwrapIndex(index);
                if (getHash(metadata, existingIndex) == hash && equalNode.execute((TruffleString) getKey(existingIndex, entries), key, TS_ENCODING)) {
                    entries[existingIndex * 2 + 1] = value;
                    break;
                }
                markCollision(metadata, indicesOffset, indexByteSize, collisionMask, bucket);
                perturb >>>= PERTURB_SHIFT;
                bucket = nextIndex(bucketsCount, bucket, perturb);
            }
        }
        entryEnd = size;
        insertions = size;
        Arrays.fill(entries, size * 2, entryCount * 2, null);
    }

    protected ObjectHashMap(ObjectHashMap original) {
        size = original.size;
        entryEnd = original.entryEnd;
        insertions = original.insertions;
        metadata = PythonUtils.arrayCopyOf(original.metadata, original.metadata.length);
        keysAndValues = PythonUtils.arrayCopyOf(original.keysAndValues, original.keysAndValues.length);
    }

    /** Return the new generation; callers must retain the result. */
    public ObjectHashMap clear() {
        return newEmptyGeneration(0);
    }

    protected ObjectHashMap newEmptyGeneration(int capacity) {
        return new ObjectHashMap(capacity, true);
    }

    public MapCursor getEntries() {
        return new MapCursor();
    }

    @CompilerDirectives.ValueType
    public static final class DictKey {
        private final Object value;
        private final long hash;

        DictKey(Object value, long hash) {
            this.value = value;
            this.hash = hash;
        }

        public Object getValue() {
            return value;
        }

        public long getPythonHash() {
            return hash;
        }
    }

    public final class MapCursor {
        private int index = -1;

        private void moveToNextValue() {
            while (index < entryEnd && ObjectHashMap.this.getValue(index) == null) {
                index++;
            }
        }

        public boolean advance() {
            index++;
            moveToNextValue();
            return index < entryEnd;
        }

        public DictKey getKey() {
            return new DictKey(ObjectHashMap.this.getKey(index), ObjectHashMap.this.getHash(index));
        }

        public Object getValue() {
            return ObjectHashMap.this.getValue(index);
        }

        public void setValue(Object value) {
            ObjectHashMap.this.setValue(index, value);
        }
    }

    int getEntryCapacity() {
        return keysAndValues.length >> 1;
    }

    private static byte[] createMetadata(int bucketsCount, int usableSize) {
        return new byte[getMetadataLength(bucketsCount, usableSize)];
    }

    private static int getBucketsCount(byte[] metadata, int entryCapacity, int indexByteSize) {
        return (metadata.length - getIndicesOffset(entryCapacity)) / indexByteSize;
    }

    static int getIndexByteSize(int entryCapacity) {
        if (entryCapacity - 1 <= MAX_BYTE_INDEX) {
            return Byte.BYTES;
        } else if (entryCapacity - 1 <= MAX_SHORT_INDEX) {
            return Short.BYTES;
        } else {
            return Integer.BYTES;
        }
    }

    @TruffleBoundary
    private static int getIndexByteSizeAfterRestart(int entryCapacity) {
        return getIndexByteSize(entryCapacity);
    }

    private static int getIndicesOffset(int entryCapacity) {
        return castMetadataInt(getIndicesOffsetLong(entryCapacity));
    }

    private static int getMetadataLength(int bucketsCount, int entryCapacity) {
        return castMetadataInt(getMetadataLengthLong(bucketsCount, entryCapacity));
    }

    private static int getHashOffset(int index) {
        return castMetadataInt((long) index * Long.BYTES);
    }

    private static int getIndexOffset(int indicesOffset, int indexByteSize, int compactIndex) {
        return indicesOffset + compactIndex * indexByteSize;
    }

    private static long getIndicesOffsetLong(int entryCapacity) {
        return (long) entryCapacity * Long.BYTES;
    }

    private static long getMetadataLengthLong(int bucketsCount, int entryCapacity) {
        return getIndicesOffsetLong(entryCapacity) + ((long) bucketsCount * getIndexByteSize(entryCapacity));
    }

    private static void ensureArraySizesFit(int bucketsCount, int entryCapacity) {
        long metadataLength = getMetadataLengthLong(bucketsCount, entryCapacity);
        if (metadataLength > Integer.MAX_VALUE || ((long) entryCapacity << 1) > Integer.MAX_VALUE) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            throw new OutOfMemoryError();
        }
    }

    private static int castMetadataInt(long value) {
        assert value >= 0 && value <= Integer.MAX_VALUE;
        return (int) value;
    }

    private static int getPhysicalCollisionMaskForIndexByteSize(int indexByteSize) {
        if (indexByteSize == Byte.BYTES) {
            return BYTE_COLLISION_MASK;
        } else if (indexByteSize == Short.BYTES) {
            return SHORT_COLLISION_MASK;
        } else {
            return COLLISION_MASK;
        }
    }

    private static int getIndex(byte[] metadata, int indicesOffset, int indexByteSize, int compactIndex) {
        int offset = getIndexOffset(indicesOffset, indexByteSize, compactIndex);
        if (indexByteSize == Byte.BYTES) {
            return decodeIndex(metadata[offset] & 0xFF, BYTE_COLLISION_MASK, BYTE_COLLISION_SHIFT);
        } else if (indexByteSize == Short.BYTES) {
            return decodeIndex(PythonUtils.ARRAY_ACCESSOR.getShort(metadata, offset) & 0xFFFF, SHORT_COLLISION_MASK, SHORT_COLLISION_SHIFT);
        } else {
            return decodeIndex(PythonUtils.ARRAY_ACCESSOR.getInt(metadata, offset), COLLISION_MASK, INT_COLLISION_SHIFT);
        }
    }

    private static int decodeIndex(int encodedValue, int physicalCollisionMask, int collisionShift) {
        int value = encodedValue & (physicalCollisionMask - 1);
        return value | ((encodedValue & physicalCollisionMask) << collisionShift);
    }

    private static void setIndex(byte[] metadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, int compactIndex, int logicalValue) {
        int encodedValue = logicalValue & ~COLLISION_MASK;
        if ((logicalValue & COLLISION_MASK) != 0) {
            encodedValue |= physicalCollisionMask;
        }
        int offset = getIndexOffset(indicesOffset, indexByteSize, compactIndex);
        if (indexByteSize == Byte.BYTES) {
            metadata[offset] = (byte) encodedValue;
        } else if (indexByteSize == Short.BYTES) {
            PythonUtils.ARRAY_ACCESSOR.putShort(metadata, offset, (short) encodedValue);
        } else {
            PythonUtils.ARRAY_ACCESSOR.putInt(metadata, offset, encodedValue);
        }
    }

    private static long getHash(byte[] metadata, int index) {
        return PythonUtils.ARRAY_ACCESSOR.getLong(metadata, getHashOffset(index));
    }

    private static void setHash(byte[] metadata, int index, long hash) {
        PythonUtils.ARRAY_ACCESSOR.putLong(metadata, getHashOffset(index), hash);
    }

    long getHash(int index) {
        return getHash(metadata, index);
    }

    private boolean needsResize(int entryCapacity, int bucketsCount) {
        // Like CPython, keep charging insertions against the budget after a pop trims the dense
        // tail. Our higher load limit can leave budget where CPython would already rebuild.
        // After a pop, compact if multiple removals outnumber live entries. Include popped entries
        // even though they no longer leave dense holes: they can still leave long sparse dummy
        // chains. The rebuild's scan amortizes over those removals.
        return entryEnd >= entryCapacity || insertions >= getUsableSize(bucketsCount) ||
                        (entryEnd < insertions && insertions - size > Math.max(1, size));
    }

    public final ObjectHashMap compactAfterBulkRemoval() {
        // Charge rebuilding to the deletions since the previous rebuild. Use the insertion count
        // so the threshold also bounds the number of dense slots an iterator may have to scan.
        if (CompilerDirectives.injectBranchProbability(SLOWPATH_PROBABILITY, insertions - size > (insertions >> 2))) {
            return rehash(size + 1, null, -1, null);
        }
        return this;
    }

    public int size() {
        return size;
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(ObjectHashMap.class)
    public abstract static class PopNode extends Node {
        public abstract Object[] execute(Node inliningTarget, ObjectHashMap map);

        @Specialization(guards = "indexByteSize == getIndexByteSize(entryCapacity)", limit = "INDEX_BYTE_SIZE_CACHE_LIMIT")
        static Object[] doPopWithRestart(Node inliningTarget, ObjectHashMap map,
                        @Bind("map.getEntryCapacity()") int entryCapacity,
                        @Cached(value = "getIndexByteSize(entryCapacity)", allowUncached = true) int indexByteSize,
                        @Cached InlinedConditionProfile emptyMapProfile,
                        @Cached InlinedCountingConditionProfile hasValueProfile,
                        @Cached InlinedCountingConditionProfile hasCollisionProfile,
                        @Cached InlinedBranchProfile lookupRestart) {
            while (true) {
                try {
                    return doPop(inliningTarget, map, map.metadata, entryCapacity, indexByteSize, emptyMapProfile, hasValueProfile, hasCollisionProfile);
                } catch (RestartLookupException ignore) {
                    lookupRestart.enter(inliningTarget);
                    entryCapacity = map.getEntryCapacity();
                    indexByteSize = getIndexByteSizeAfterRestart(entryCapacity);
                }
            }
        }

        private static boolean isIndex(int indexInIndices, int indexToFind) {
            return indexInIndices != DUMMY_INDEX && indexInIndices != EMPTY_INDEX && indexToFind == unwrapIndex(indexInIndices);
        }

        private static Object[] doPop(Node inliningTarget, ObjectHashMap map, byte[] metadata, int entryCapacity, int indexByteSize,
                        @Cached InlinedConditionProfile emptyMapProfile,
                        @Cached InlinedCountingConditionProfile hasValueProfile,
                        @Cached InlinedCountingConditionProfile hasCollisionProfile) throws RestartLookupException {
            if (emptyMapProfile.profile(inliningTarget, map.size() == 0)) {
                return null;
            }
            Object[] localKeysAndValues = map.keysAndValues;
            int indicesLen = getBucketsCount(metadata, entryCapacity, indexByteSize);
            int indicesOffset = getIndicesOffset(entryCapacity);
            int physicalCollisionMask = getPhysicalCollisionMaskForIndexByteSize(indexByteSize);
            while (map.entryEnd > 0) {
                int i = map.entryEnd - 1;
                Object value = getValue(i, localKeysAndValues);
                if (hasValueProfile.profile(inliningTarget, value != null)) {
                    // We can remove the item from the compact arrays
                    var result = new Object[]{map.getKey(i), value};
                    // We need to find the slot in the sparse indices array
                    long hash = map.getHash(i);
                    int compactIndex = getIndex(indicesLen, hash);
                    int index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
                    if (hasCollisionProfile.profile(inliningTarget, isIndex(index, i))) {
                        setIndex(metadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex, DUMMY_INDEX);
                    } else {
                        removeBucketWithIndex(map, metadata, indicesOffset, indexByteSize, physicalCollisionMask, indicesLen, hash, compactIndex, i, result);
                    }
                    // Only remove the slot now, removeBucketWithIndex can restart the search
                    map.setValue(i, null);
                    map.setKey(i, null);
                    map.entryEnd = i;
                    map.size--;
                    return result;
                }
                // The sparse bucket is already a dummy. Trim this hole so the next pop skips it.
                map.entryEnd = i;
            }
            assert map.size == 0;
            return null;
        }

        private static void removeBucketWithIndex(ObjectHashMap map, byte[] metadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, int indicesLen, long hash,
                        int initialCompactIndex, int indexToFind, Object[] entry)
                        throws RestartLookupException {
            int searchLimit = indicesLen + PERTURB_SHIFTS_COUT;
            long perturb = hash;
            int compactIndex = initialCompactIndex;
            for (int i = 0; i < searchLimit; i++) {
                // A safepoint can change the tail or replace this entry without reallocating.
                if (map.entryEnd != indexToFind + 1 ||
                                map.getKey(indexToFind) != entry[0] || map.getValue(indexToFind) != entry[1] || map.getHash(indexToFind) != hash) {
                    throw RestartLookupException.INSTANCE;
                }
                perturb >>>= PERTURB_SHIFT;
                compactIndex = nextIndex(indicesLen, compactIndex, perturb);
                int index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
                if (isIndex(index, indexToFind)) {
                    setIndex(metadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex, DUMMY_INDEX);
                    return;
                }
            }
            throw CompilerDirectives.shouldNotReachHere();
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(ObjectHashMap.class)
    public abstract static class GetNode extends Node {
        public final Object executeAssumingStableStorage(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash) {
            try {
                return executeChecked(frame, inliningTarget, map, key, keyHash, null);
            } catch (StorageChangedException e) {
                // Raw callers probe a private keyword accumulator or the private copy used by dict-items XOR.
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }

        abstract Object executeChecked(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, PHashingCollection owner) throws StorageChangedException;

        @Specialization(guards = "indexByteSize == getIndexByteSize(entryCapacity)", limit = "INDEX_BYTE_SIZE_CACHE_LIMIT")
        static Object doGetWithRestart(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, PHashingCollection owner,
                        @Bind("map.getEntryCapacity()") int entryCapacity,
                        @Cached(value = "getIndexByteSize(entryCapacity)", allowUncached = true) int indexByteSize,
                        @Cached InlinedBranchProfile lookupRestart,
                        @Cached InlinedCountingConditionProfile foundNullKey,
                        @Cached InlinedCountingConditionProfile foundSameHashKey,
                        @Cached InlinedCountingConditionProfile foundEqKey,
                        @Cached InlinedCountingConditionProfile collisionFoundNoValue,
                        @Cached InlinedCountingConditionProfile collisionFoundEqKey,
                        @Cached KeysEqualNode eqNode) throws StorageChangedException {
            while (true) {
                try {
                    return doGet(frame, map, key, keyHash, owner, indexByteSize, entryCapacity, inliningTarget, foundNullKey, foundSameHashKey,
                                    foundEqKey, collisionFoundNoValue, collisionFoundEqKey, eqNode);
                } catch (RestartLookupException ignore) {
                    lookupRestart.enter(inliningTarget);
                    TruffleSafepoint.poll(inliningTarget);
                }
            }
        }

        static Object doGet(Frame frame, ObjectHashMap map, Object key, long keyHash, PHashingCollection owner, int indexByteSize, int entryCapacity,
                        Node inliningTarget,
                        InlinedCountingConditionProfile foundNullKey,
                        InlinedCountingConditionProfile foundSameHashKey,
                        InlinedCountingConditionProfile foundEqKey,
                        InlinedCountingConditionProfile collisionFoundNoValue,
                        InlinedCountingConditionProfile collisionFoundEqKey,
                        KeysEqualNode eqNode) throws RestartLookupException, StorageChangedException {
            assert map.checkInternalState(entryCapacity, indexByteSize);
            byte[] metadata = map.metadata;
            int indicesLen = getBucketsCount(metadata, entryCapacity, indexByteSize);
            int indicesOffset = getIndicesOffset(entryCapacity);

            int compactIndex = getIndex(indicesLen, keyHash);
            int index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
            if (foundNullKey.profile(inliningTarget, index == EMPTY_INDEX)) {
                return null;
            }
            if (foundSameHashKey.profile(inliningTarget, index != DUMMY_INDEX)) {
                int unwrappedIndex = unwrapIndex(index);
                if (foundEqKey.profile(inliningTarget, eqNode.execute(frame, inliningTarget, map, unwrappedIndex, key, keyHash, owner, map, indicesOffset, indexByteSize, compactIndex))) {
                    return map.getValue(unwrappedIndex);
                } else if (!isCollision(getIndex(metadata, indicesOffset, indexByteSize, compactIndex))) {
                    // ^ note: we need to re-read the bucket,
                    // it may have been changed during __eq__
                    return null;
                }
            }

            return getCollision(frame, map, key, keyHash, owner, inliningTarget, collisionFoundNoValue, collisionFoundEqKey, eqNode, metadata, indicesOffset, indexByteSize, indicesLen,
                            compactIndex);
        }

        @InliningCutoff
        private static Object getCollision(Frame frame, ObjectHashMap map, Object key, long keyHash, PHashingCollection owner, Node inliningTarget,
                        InlinedCountingConditionProfile collisionFoundNoValue,
                        InlinedCountingConditionProfile collisionFoundEqKey,
                        KeysEqualNode eqNode, byte[] metadata, int indicesOffset, int indexByteSize, int indicesLen, int compactIndex) throws RestartLookupException,
                        StorageChangedException {
            int index;
            // collision: intentionally counted loop
            long perturb = keyHash;
            int searchLimit = indicesLen + PERTURB_SHIFTS_COUT;
            int i = 0;
            try {
                for (; i < searchLimit; i++) {
                    checkStorage(owner, map);
                    perturb >>>= PERTURB_SHIFT;
                    compactIndex = nextIndex(indicesLen, compactIndex, perturb);
                    index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
                    if (collisionFoundNoValue.profile(inliningTarget, index == EMPTY_INDEX)) {
                        return null;
                    }
                    if (index != DUMMY_INDEX) {
                        int unwrappedIndex = unwrapIndex(index);
                        if (collisionFoundEqKey.profile(inliningTarget, eqNode.execute(frame, inliningTarget, map, unwrappedIndex, key, keyHash, owner, map, indicesOffset, indexByteSize,
                                        compactIndex))) {
                            return map.getValue(unwrappedIndex);
                        } else if (!isCollision(getIndex(metadata, indicesOffset, indexByteSize, compactIndex))) {
                            // ^ note: we need to re-read the bucket,
                            // it may have been changed during __eq__
                            return null;
                        }
                    }
                    TruffleSafepoint.poll(inliningTarget);
                }
            } finally {
                LoopNode.reportLoopCount(eqNode, i);
            }
            // The sparse index always retains an empty bucket, even if every live entry was
            // deleted. The bounded probe must encounter it.
            throw CompilerDirectives.shouldNotReachHere();
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(ObjectHashMap.class)
    public abstract static class PutNode extends Node {
        public final ObjectHashMap putAssumingStableStorage(Frame frame, Node inliningTarget, ObjectHashMap map, DictKey key, Object value) {
            return executeAssumingStableStorage(frame, inliningTarget, map, key.getValue(), key.getPythonHash(), value);
        }

        public final ObjectHashMap putAssumingStableStorage(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, Object value) {
            return executeAssumingStableStorage(frame, inliningTarget, map, key, keyHash, value);
        }

        public static ObjectHashMap putUncachedAssumingStableStorage(ObjectHashMap map, Object key, long keyHash, Object value) {
            return PutNodeGen.getUncached().executeAssumingStableStorage(null, null, map, key, keyHash, value);
        }

        public final ObjectHashMap executeAssumingStableStorage(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, Object value) {
            try {
                return executeChecked(frame, inliningTarget, map, key, keyHash, value, null, map);
            } catch (StorageChangedException e) {
                // Raw callers build literals, copies, and other private results. Published maps use an owner.
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }

        final ObjectHashMap executeChecked(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, Object value, PHashingCollection owner, HashingStorage expectedStorage)
                        throws StorageChangedException {
            return (ObjectHashMap) executePut(frame, inliningTarget, map, key, keyHash, value, owner, expectedStorage, false);
        }

        /**
         * Returns the existing value, or inserts the default and returns {@code null}.
         */
        final Object putIfAbsent(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, Object value, PHashingCollection owner) throws StorageChangedException {
            return executePut(frame, inliningTarget, map, key, keyHash, value, owner, map, true);
        }

        abstract Object executePut(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, Object value, PHashingCollection owner, HashingStorage expectedStorage,
                        boolean keepExisting) throws StorageChangedException;

        @Specialization(guards = "indexByteSize == getIndexByteSize(entryCapacity)", limit = "INDEX_BYTE_SIZE_CACHE_LIMIT")
        static Object doPutWithRestart(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, Object value, PHashingCollection owner, HashingStorage expectedStorage,
                        boolean keepExisting,
                        @Bind("map.getEntryCapacity()") int entryCapacity,
                        @Cached(value = "getIndexByteSize(entryCapacity)", allowUncached = true) int indexByteSize,
                        @Cached InlinedBranchProfile lookupRestart,
                        @Cached InlinedCountingConditionProfile foundNullKey,
                        @Cached InlinedCountingConditionProfile foundEqKey,
                        @Cached InlinedCountingConditionProfile collisionFoundNoValue,
                        @Cached InlinedCountingConditionProfile collisionFoundEqKey,
                        @Cached InlinedBranchProfile rehash1Profile,
                        @Cached InlinedBranchProfile rehash2Profile,
                        @Cached KeysEqualNode eqNode) throws StorageChangedException {
            while (true) {
                try {
                    return doPut(frame, map, key, keyHash, value, owner, expectedStorage, keepExisting, entryCapacity, indexByteSize, inliningTarget, foundNullKey, foundEqKey,
                                    collisionFoundNoValue, collisionFoundEqKey, rehash1Profile, rehash2Profile,
                                    eqNode);
                } catch (RestartLookupException ignore) {
                    lookupRestart.enter(inliningTarget);
                    TruffleSafepoint.poll(inliningTarget);
                }
            }
        }

        static Object doPut(Frame frame, ObjectHashMap map, Object key, long keyHash, Object value, PHashingCollection owner, HashingStorage expectedStorage, boolean keepExisting,
                        int entryCapacity, int indexByteSize,
                        Node inliningTarget,
                        InlinedCountingConditionProfile foundNullKey,
                        InlinedCountingConditionProfile foundEqKey,
                        InlinedCountingConditionProfile collisionFoundNoValue,
                        InlinedCountingConditionProfile collisionFoundEqKey,
                        InlinedBranchProfile rehash1Profile,
                        InlinedBranchProfile rehash2Profile,
                        KeysEqualNode eqNode) throws RestartLookupException, StorageChangedException {
            assert map.checkInternalState(entryCapacity, indexByteSize);
            byte[] metadata = map.metadata;
            int indicesLen = getBucketsCount(metadata, entryCapacity, indexByteSize);
            int indicesOffset = getIndicesOffset(entryCapacity);
            int physicalCollisionMask = getPhysicalCollisionMaskForIndexByteSize(indexByteSize);

            int compactIndex = getIndex(indicesLen, keyHash);
            int index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
            if (foundNullKey.profile(inliningTarget, index == EMPTY_INDEX)) {
                return putNew(map, metadata, indicesOffset, indexByteSize, physicalCollisionMask, entryCapacity, indicesLen, inliningTarget, rehash1Profile, key, keyHash, value,
                                compactIndex, false, owner, keepExisting);
            }

            if (foundEqKey.profile(inliningTarget, index != DUMMY_INDEX &&
                            eqNode.execute(frame, inliningTarget, map, unwrapIndex(index), key, keyHash, owner, expectedStorage, indicesOffset, indexByteSize, compactIndex))) {
                return putExisting(map, index, value, keepExisting);
            }

            return putCollision(frame, map, key, keyHash, value, owner, expectedStorage, keepExisting, inliningTarget, collisionFoundNoValue, collisionFoundEqKey, rehash2Profile, eqNode,
                            metadata, indicesOffset, indexByteSize, physicalCollisionMask, entryCapacity, indicesLen, compactIndex, index);
        }

        private static Object putExisting(ObjectHashMap map, int index, Object value, boolean keepExisting) {
            int entryIndex = unwrapIndex(index);
            if (keepExisting) {
                return map.getValue(entryIndex);
            }
            map.setValue(entryIndex, value);
            return map;
        }

        private static Object putNew(ObjectHashMap map, byte[] metadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, int entryCapacity, int indicesLen,
                        Node inliningTarget, InlinedBranchProfile rehashProfile, Object key, long keyHash, Object value, int compactIndex, boolean reuseDummy,
                        PHashingCollection owner, boolean keepExisting) {
            ObjectHashMap result = map.putInNewSlot(metadata, indicesOffset, indexByteSize, physicalCollisionMask, entryCapacity, indicesLen, inliningTarget, rehashProfile, key, keyHash, value,
                            compactIndex, reuseDummy);
            if (keepExisting) {
                if (result != map) {
                    owner.setDictStorage(result);
                }
                return null;
            }
            return result;
        }

        @InliningCutoff
        private static Object putCollision(Frame frame, ObjectHashMap map, Object key, long keyHash, Object value, PHashingCollection owner, HashingStorage expectedStorage, boolean keepExisting,
                        Node inliningTarget,
                        InlinedCountingConditionProfile collisionFoundNoValue, InlinedCountingConditionProfile collisionFoundEqKey,
                        InlinedBranchProfile rehash2Profile, KeysEqualNode eqNode,
                        byte[] metadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, int entryCapacity, int indicesLen, int compactIndex, int index)
                        throws RestartLookupException, StorageChangedException {
            markCollision(metadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex);
            boolean canReuseDummy = !FREE_THREADING;
            int firstDummy = canReuseDummy && index == DUMMY_INDEX ? compactIndex : -1;
            long perturb = keyHash;
            int searchLimit = indicesLen + PERTURB_SHIFTS_COUT;
            int i = 0;
            try {
                for (; i < searchLimit; i++) {
                    checkStorage(owner, expectedStorage);
                    perturb >>>= PERTURB_SHIFT;
                    compactIndex = nextIndex(indicesLen, compactIndex, perturb);
                    index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
                    if (collisionFoundNoValue.profile(inliningTarget, index == EMPTY_INDEX)) {
                        boolean reuseDummy = firstDummy >= 0;
                        if (reuseDummy && getIndex(metadata, indicesOffset, indexByteSize, firstDummy) != DUMMY_INDEX) {
                            // A comparison may have inserted the sought key into this bucket.
                            throw RestartLookupException.INSTANCE;
                        }
                        return putNew(map, metadata, indicesOffset, indexByteSize, physicalCollisionMask, entryCapacity, indicesLen, inliningTarget, rehash2Profile, key, keyHash, value,
                                        reuseDummy ? firstDummy : compactIndex, reuseDummy, owner, keepExisting);
                    }
                    if (collisionFoundEqKey.profile(inliningTarget, index != DUMMY_INDEX &&
                                    eqNode.execute(frame, inliningTarget, map, unwrapIndex(index), key, keyHash, owner, expectedStorage, indicesOffset, indexByteSize, compactIndex))) {
                        return putExisting(map, index, value, keepExisting);
                    }
                    // Finish the lookup before reusing a dummy. An equal key can follow it.
                    if (canReuseDummy && firstDummy < 0 && index == DUMMY_INDEX) {
                        firstDummy = compactIndex;
                    }
                    markCollision(metadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex);
                    TruffleSafepoint.poll(inliningTarget);
                }
            } finally {
                LoopNode.reportLoopCount(eqNode, i);
            }
            // There is always an empty bucket: the insertion budget caps sparse occupancy.
            throw CompilerDirectives.shouldNotReachHere();
        }
    }

    /**
     * Inserts a key for which a lookup has already missed, without calling Python equality again.
     */
    @TruffleBoundary
    public final ObjectHashMap putKnownAbsent(Object key, long hash, Object value) {
        int entryCapacity = getEntryCapacity();
        int indexByteSize = getIndexByteSize(entryCapacity);
        int bucketsCount = getBucketsCount(metadata, entryCapacity, indexByteSize);
        if (needsResize(entryCapacity, bucketsCount)) {
            return rehashAndPut(key, hash, value);
        }
        insertNewKey(metadata, bucketsCount, getIndicesOffset(entryCapacity), indexByteSize, getPhysicalCollisionMaskForIndexByteSize(indexByteSize), key, hash, value);
        return this;
    }

    // Internal helper: it is not profiling, never rehashes, and it assumes that the hash map never
    // contains the key that we are inserting
    private void insertNewKey(byte[] localMetadata, int indicesLen, int indicesOffset, int indexByteSize, int physicalCollisionMask, Object key, long keyHash, Object value) {
        assert localMetadata == this.metadata;
        int compactIndex = getIndex(indicesLen, keyHash);
        int index = getIndex(localMetadata, indicesOffset, indexByteSize, compactIndex);
        if (index == EMPTY_INDEX) {
            putInNewSlot(localMetadata, indicesOffset, indexByteSize, physicalCollisionMask, key, keyHash, value, compactIndex, false);
            return;
        }

        // collision
        markCollision(localMetadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex);
        long perturb = keyHash;
        int searchLimit = indicesLen + PERTURB_SHIFTS_COUT;
        for (int i = 0; i < searchLimit; i++) {
            perturb >>>= PERTURB_SHIFT;
            compactIndex = nextIndex(indicesLen, compactIndex, perturb);
            index = getIndex(localMetadata, indicesOffset, indexByteSize, compactIndex);
            if (index == EMPTY_INDEX) {
                putInNewSlot(localMetadata, indicesOffset, indexByteSize, physicalCollisionMask, key, keyHash, value, compactIndex, false);
                return;
            }
            markCollision(localMetadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex);
        }
        // A replacement generation has enough empty buckets for every copied entry and the
        // requested insertion.
        throw CompilerDirectives.shouldNotReachHere();
    }

    private ObjectHashMap putInNewSlot(byte[] localMetadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, int entryCapacity, int bucketsCount, Node inliningTarget,
                    InlinedBranchProfile rehashProfile, Object key, long keyHash, Object value, int compactIndex, boolean reuseDummy) {
        assert metadata == localMetadata;
        assert entryCapacity == getEntryCapacity();
        if (CompilerDirectives.injectBranchProbability(SLOWPATH_PROBABILITY, needsResize(entryCapacity, bucketsCount))) {
            rehashProfile.enter(inliningTarget);
            return rehashAndPut(key, keyHash, value);
        }
        putInNewSlot(localMetadata, indicesOffset, indexByteSize, physicalCollisionMask, key, keyHash, value, compactIndex, reuseDummy);
        return this;
    }

    private void putInNewSlot(byte[] localMetadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, Object key, long keyHash, Object value, int compactIndex,
                    boolean reuseDummy) {
        assert getIndex(localMetadata, indicesOffset, indexByteSize, compactIndex) == (reuseDummy ? DUMMY_INDEX : EMPTY_INDEX);
        int index = entryEnd + INDEX_OFFSET;
        if (reuseDummy) {
            // Existing probe chains can continue past this bucket.
            index |= COLLISION_MASK;
        }
        int newIndex = entryEnd;
        setKey(newIndex, key);
        setValue(newIndex, value);
        setHash(localMetadata, newIndex, keyHash);
        setIndex(localMetadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex, index);
        entryEnd++;
        insertions++;
        size++;
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(ObjectHashMap.class)
    public abstract static class RemoveNode extends Node {
        public final Object executeAssumingStableStorage(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash) {
            try {
                return executeChecked(frame, inliningTarget, map, key, keyHash, null);
            } catch (StorageChangedException e) {
                // Raw deletion operates on the private accumulators used by set and dict-items XOR.
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }

        abstract Object executeChecked(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, PHashingCollection owner) throws StorageChangedException;

        @Specialization(guards = "indexByteSize == getIndexByteSize(entryCapacity)", limit = "INDEX_BYTE_SIZE_CACHE_LIMIT")
        static Object doRemoveWithRestart(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, PHashingCollection owner,
                        @Bind("map.getEntryCapacity()") int entryCapacity,
                        @Cached(value = "getIndexByteSize(entryCapacity)", allowUncached = true) int indexByteSize,
                        @Cached InlinedBranchProfile lookupRestart,
                        @Cached InlinedCountingConditionProfile foundNullKey,
                        @Cached InlinedCountingConditionProfile foundEqKey,
                        @Cached InlinedCountingConditionProfile collisionFoundNoValue,
                        @Cached InlinedCountingConditionProfile collisionFoundEqKey,
                        @Cached KeysEqualNode eqNode) throws StorageChangedException {
            while (true) {
                try {
                    return doRemove(frame, inliningTarget, map, key, keyHash, owner, entryCapacity, indexByteSize, foundNullKey, foundEqKey,
                                    collisionFoundNoValue, collisionFoundEqKey,
                                    eqNode);
                } catch (RestartLookupException ignore) {
                    lookupRestart.enter(inliningTarget);
                    TruffleSafepoint.poll(inliningTarget);
                }
            }
        }

        static Object doRemove(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, PHashingCollection owner, int entryCapacity, int indexByteSize,
                        InlinedCountingConditionProfile foundNullKey,
                        InlinedCountingConditionProfile foundEqKey,
                        InlinedCountingConditionProfile collisionFoundNoValue,
                        InlinedCountingConditionProfile collisionFoundEqKey,
                        KeysEqualNode eqNode) throws RestartLookupException, StorageChangedException {
            assert map.checkInternalState(entryCapacity, indexByteSize);
            byte[] metadata = map.metadata;
            int indicesLen = getBucketsCount(metadata, entryCapacity, indexByteSize);
            int indicesOffset = getIndicesOffset(entryCapacity);
            int physicalCollisionMask = getPhysicalCollisionMaskForIndexByteSize(indexByteSize);

            // Note: CPython is not shrinking the capacity of the hash table on delete, we do the
            // same
            int compactIndex = getIndex(indicesLen, keyHash);
            int index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
            if (foundNullKey.profile(inliningTarget, index == EMPTY_INDEX)) {
                return null; // not found
            }

            int unwrappedIndex = unwrapIndex(index);
            if (foundEqKey.profile(inliningTarget, index != DUMMY_INDEX &&
                            eqNode.execute(frame, inliningTarget, map, unwrappedIndex, key, keyHash, owner, map, indicesOffset, indexByteSize, compactIndex))) {
                return removeEntry(map, metadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex, unwrappedIndex);
            }
            return removeCollision(frame, inliningTarget, map, key, keyHash, owner, collisionFoundNoValue, collisionFoundEqKey, eqNode, metadata, indicesOffset, indexByteSize,
                            physicalCollisionMask, indicesLen, compactIndex);
        }

        private static Object removeEntry(ObjectHashMap map, byte[] metadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, int compactIndex, int entryIndex) {
            Object result = map.getValue(entryIndex);
            setIndex(metadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex, DUMMY_INDEX);
            map.setValue(entryIndex, null);
            map.setKey(entryIndex, null);
            map.size--;
            return result;
        }

        @InliningCutoff
        private static Object removeCollision(Frame frame, Node inliningTarget, ObjectHashMap map, Object key, long keyHash, PHashingCollection owner,
                        InlinedCountingConditionProfile collisionFoundNoValue, InlinedCountingConditionProfile collisionFoundEqKey,
                        KeysEqualNode eqNode, byte[] metadata, int indicesOffset, int indexByteSize, int physicalCollisionMask, int indicesLen, int compactIndex)
                        throws RestartLookupException, StorageChangedException {
            int unwrappedIndex;
            long perturb = keyHash;
            int searchLimit = indicesLen + PERTURB_SHIFTS_COUT;
            int i = 0;
            try {
                for (; i < searchLimit; i++) {
                    checkStorage(owner, map);
                    perturb >>>= PERTURB_SHIFT;
                    compactIndex = nextIndex(indicesLen, compactIndex, perturb);
                    int index = getIndex(metadata, indicesOffset, indexByteSize, compactIndex);
                    if (collisionFoundNoValue.profile(inliningTarget, index == EMPTY_INDEX)) {
                        return null;
                    }
                    unwrappedIndex = unwrapIndex(index);
                    if (collisionFoundEqKey.profile(inliningTarget, index != DUMMY_INDEX &&
                                    eqNode.execute(frame, inliningTarget, map, unwrappedIndex, key, keyHash, owner, map, indicesOffset, indexByteSize, compactIndex))) {
                        return removeEntry(map, metadata, indicesOffset, indexByteSize, physicalCollisionMask, compactIndex, unwrappedIndex);
                    }
                    TruffleSafepoint.poll(inliningTarget);
                }
            } finally {
                LoopNode.reportLoopCount(eqNode, i);
            }
            // The sparse index retains an empty bucket regardless of how many entries were
            // deleted, so the bounded probe cannot exhaust the table.
            throw CompilerDirectives.shouldNotReachHere();
        }
    }

    static final class RestartLookupException extends Exception {
        private static final long serialVersionUID = -5517471989238569331L;
        private static final RestartLookupException INSTANCE = new RestartLookupException();

        public RestartLookupException() {
            super(null, null);
        }

        @SuppressWarnings("sync-override")
        @Override
        public Throwable fillInStackTrace() {
            return this;
        }
    }

    private static void checkStorage(PHashingCollection owner, HashingStorage expectedStorage) throws StorageChangedException {
        if (owner != null) {
            owner.checkStorage(expectedStorage);
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class KeysEqualNode extends Node {
        abstract boolean execute(Frame frame, Node inliningTarget, ObjectHashMap map, int index, Object key, long keyHash, PHashingCollection owner, HashingStorage expectedStorage,
                        int indicesOffset, int indexByteSize, int compactIndex) throws RestartLookupException, StorageChangedException;

        @Specialization
        static boolean compare(Frame frame, Node inliningTarget, ObjectHashMap map, int index, Object key, long keyHash, PHashingCollection owner, HashingStorage expectedStorage,
                        int indicesOffset, int indexByteSize, int compactIndex,
                        @Cached InlinedConditionProfile bothStrings,
                        @Cached TruffleString.EqualNode equalNode,
                        @Cached PyObjectRichCompareBool eqNode) throws RestartLookupException, StorageChangedException {
            if (map.getHash(index) != keyHash) {
                return false;
            }
            Object originalKey = map.getKey(index);
            if (originalKey == key) {
                return true;
            }
            if (bothStrings.profile(inliningTarget, originalKey instanceof TruffleString && key instanceof TruffleString)) {
                return equalNode.execute((TruffleString) originalKey, (TruffleString) key, TS_ENCODING);
            }
            boolean result = eqNode.executeEq(frame, inliningTarget, originalKey, key);
            checkStorage(owner, expectedStorage);
            // Like CPython, verify that the dense entry still holds the original key. Our callers
            // also use the sparse bucket, which can move on reinsertion even for the same dense entry.
            if (map.getKey(index) != originalKey || unwrapIndex(getIndex(map.metadata, indicesOffset, indexByteSize, compactIndex)) != index) {
                throw RestartLookupException.INSTANCE;
            }
            return result;
        }
    }

    /**
     * Called when we need space for new entry, it also inserts that entry.
     */
    private ObjectHashMap rehashAndPut(Object newKey, long newKeyHash, Object newValue) {
        return rehash(size + 1, newKey, newKeyHash, newValue);
    }

    /**
     * Reserve for a bulk insertion whose keys may overlap existing keys. Like the constructor, cap
     * speculative allocation so an overestimate does not cause an unnecessarily early memory error.
     * Larger maps and maps with deleted entries continue to grow on demand. Accept a long so callers
     * can add the current and incoming sizes without integer overflow.
     */
    public ObjectHashMap ensureCapacity(long newCapacity) {
        assert newCapacity >= size;
        if (newCapacity == size) {
            return this;
        }
        // Rehashing compacts deleted entries. A duplicate-only update must not move entries
        // underneath live iterators, so leave maps with holes to grow on actual insertion.
        if (entryEnd != size) {
            return this;
        }
        int limit = getUsableSize(MAX_PREALLOCATED_INDICES_SIZE);
        if (size >= limit) {
            return this;
        }
        int capacity = (int) Math.min(newCapacity, limit);
        int additionalEntries = capacity - size;
        int entryCapacity = getEntryCapacity();
        int bucketsCount = getBucketsCount(metadata, entryCapacity, getIndexByteSize(entryCapacity));
        if (additionalEntries <= entryCapacity - entryEnd && additionalEntries <= getUsableSize(bucketsCount) - insertions) {
            return this;
        }
        return rehash(Math.max(capacity, entryCapacity), null, -1, null);
    }

    /**
     * Called when we need space for new entry/entries. It determines the new size from the number of
     * slots occupied by real values (i.e., does not count dummy entries), so the new size may be
     * actually smaller than the old size if there were many dummy entries. The rehashing also removes
     * the dummy entries. If the {@code newKey} argument is non-{@code null}, it also inserts given
     * key/value with given hash.
     */
    @TruffleBoundary
    private ObjectHashMap rehash(int newSize, Object newKey, long newKeyHash, Object newValue) {
        assert newSize > size;
        ObjectHashMap result = newEmptyGeneration(newSize);
        byte[] localMetadata = result.metadata;
        int entryCapacity = result.getEntryCapacity();
        int indexByteSize = getIndexByteSize(entryCapacity);
        int indicesLen = getBucketsCount(localMetadata, entryCapacity, indexByteSize);
        int indicesOffset = getIndicesOffset(entryCapacity);
        int physicalCollisionMask = getPhysicalCollisionMaskForIndexByteSize(indexByteSize);
        for (int i = 0; i < entryEnd; i++) {
            Object value = getValue(i);
            if (value != null) {
                result.insertNewKey(localMetadata, indicesLen, indicesOffset, indexByteSize, physicalCollisionMask, getKey(i), getHash(i), value);
            }
        }
        assert result.size == size;
        if (newKey != null) {
            result.insertNewKey(localMetadata, indicesLen, indicesOffset, indexByteSize, physicalCollisionMask, newKey, newKeyHash, newValue);
        }
        return result;
    }

    private static int getRequestedEntryCapacity(int requestedCapacity, int bucketsCount) {
        if (requestedCapacity <= TIGHT_ENTRY_CAPACITY_LIMIT) {
            return requestedCapacity;
        }
        return getUsableSize(bucketsCount);
    }

    private static int nextIndex(int indicesLen, int i, long perturb) {
        return getIndex(indicesLen, i * 5L + perturb + 1L);
    }

    private static int getIndex(int indicesLen, long hash) {
        // since buckets count is power of 2, the & works as modulo
        return (int) (hash & (indicesLen - 1));
    }

    private static int getUsableSize(int bucketsCount) {
        int minFreeBuckets = Math.max(2, bucketsCount >> 2);
        return bucketsCount - minFreeBuckets + 1;
    }

    private static int getMinBucketsCount(int requiredEntries) {
        int bucketsCount = INITIAL_INDICES_SIZE;
        while (getUsableSize(bucketsCount) < requiredEntries) {
            if (bucketsCount > Integer.MAX_VALUE >> 1) {
                // The backing arrays cannot grow past Java array indexing limits. The exact packed
                // metadata bound is checked by ensureArraySizesFit.
                throw new OutOfMemoryError();
            }
            bucketsCount <<= 1;
        }
        return bucketsCount;
    }

    public static Object getKey(int index, Object[] keysAndValues) {
        return keysAndValues[index << 1];
    }

    public static Object getValue(int index, Object[] keysAndValues) {
        return keysAndValues[(index << 1) + 1];
    }

    public Object getKey(int index) {
        return getKey(index, keysAndValues);
    }

    public ObjectSequenceStorage getKeys(Node inliningTarget) {
        int index = 0;
        ArrayBuilder<Object> keys = new ArrayBuilder<>(size);
        while (index < entryEnd) {
            Object val = getValue(index);
            if (val != null) {
                keys.add(getKey(index));
            }
            index++;
        }
        LoopNode.reportLoopCount(inliningTarget, index);
        return keys.toObjectSequenceStorage();
    }

    public Object getValue(int index) {
        return getValue(index, keysAndValues);
    }

    public void setValue(int index, Object value) {
        keysAndValues[(index << 1) + 1] = value;
    }

    public void setKey(int index, Object key) {
        keysAndValues[(index << 1)] = key;
    }

    private boolean checkInternalState(int entryCapacity, int indexByteSize) {
        // We must have at least one empty slot, collision resolution relies on the fact that it is
        // always going to find an empty slot
        assert insertions < getBucketsCount(metadata, entryCapacity, indexByteSize) : insertions;
        return true;
    }

    private static boolean isPow2(int n) {
        return Integer.bitCount(n) == 1;
    }
}
