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
package com.oracle.graal.python.test.objects;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyExecutable;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageForEach;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageForEachCallback;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetReverseIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKey;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorNext;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap.MapCursor;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap.PutNode;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMapFactory.GetNodeGen;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMapFactory.PopNodeGen;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMapFactory.RemoveNodeGen;
import com.oracle.graal.python.builtins.objects.set.PSet;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.test.PythonTests;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.interop.TruffleObject;
import com.oracle.truffle.api.nodes.Node;

public class ObjectHashMapTests {
    /** Mirrors a raw-map owner: every operation that rebuilds must retain its result. */
    private static final class MapReference {
        ObjectHashMap storage = new ObjectHashMap();

        int size() {
            return storage.size();
        }

        void clear() {
            storage = storage.clear();
        }

        void ensureCapacity(long capacity) {
            storage = storage.ensureCapacity(capacity);
        }

        MapCursor getEntries() {
            return storage.getEntries();
        }
    }

    public static final class DictKey implements TruffleObject {
        final long hash;

        DictKey(long hash) {
            this.hash = hash;
        }
    }

    private Context context;
    private GilNode.UncachedAcquire gil;

    @Before
    public void enterContext() {
        context = PythonTests.enterContext();
        gil = GilNode.uncachedAcquire();
    }

    @After
    public void closeContext() {
        try {
            if (gil != null) {
                gil.close();
            }
        } finally {
            PythonTests.closeContext();
        }
    }

    private static Object unwrap(Value value) {
        return PythonContext.get(null).getEnv().asGuestValue(value);
    }

    @SuppressWarnings("try")
    private static void setComparisonCallback(Value key, Runnable callback) {
        key.putMember("on_compare", (ProxyExecutable) args -> {
            try (GilNode.UncachedAcquire ignored = GilNode.uncachedAcquire()) {
                callback.run();
            }
            return null;
        });
    }

    private Value newComparisonKey() {
        return context.eval("python", """
                        class ComparisonKey:
                            on_compare = None
                            equal = False

                            def __eq__(self, other):
                                callback = self.on_compare
                                if callback is not None:
                                    self.on_compare = None
                                    callback()
                                return self.equal

                        ComparisonKey()
                        """);
    }

    @Test
    public void testRetiredGenerations() {
        ObjectHashMap original = EconomicMapStorage.create(1);
        original = PutNode.putUncachedAssumingStableStorage(original, 0L, 0, "zero");
        ObjectHashMap grown = PutNode.putUncachedAssumingStableStorage(original, 1L, 1, "one");
        Assert.assertNotSame(original, grown);
        assertTrue(grown instanceof EconomicMapStorage);
        assertEquals(1, original.size());
        assertNull(GetNodeGen.getUncached().executeAssumingStableStorage(null, null, original, 1L, 1));
        ObjectHashMap reserved = grown.ensureCapacity(100);
        Assert.assertNotSame(grown, reserved);
        ObjectHashMap cleared = reserved.clear();
        Assert.assertNotSame(reserved, cleared);
        assertEquals(0, cleared.size());
        assertEquals(2, reserved.size());
        assertEquals("one", GetNodeGen.getUncached().executeAssumingStableStorage(null, null, reserved, 1L, 1));
    }

    @Test
    public void testDeletionDoesNotReuseEntrySlots() {
        ObjectHashMap map = EconomicMapStorage.create(4);
        for (long i = 0; i < 4; i++) {
            map = PutNode.putUncachedAssumingStableStorage(map, i, i, i);
        }
        RemoveNodeGen.getUncached().executeAssumingStableStorage(null, null, map, 0L, 0);
        assertNull(map.getKey(0));
        ObjectHashMap replacement = PutNode.putUncachedAssumingStableStorage(map, 4L, 4, 4L);
        Assert.assertNotSame(map, replacement);
        assertNull(map.getKey(0));
        assertEquals(1L, map.getKey(1));
        assertEquals(3, map.size());
        assertEquals(4, replacement.size());
    }

    @Test
    public void testPopReusesEntrySlotsWithoutRestoringInsertionBudget() {
        ObjectHashMap map = EconomicMapStorage.create(2);
        map = PutNode.putUncachedAssumingStableStorage(map, 0L, 0, "zero");
        map = PutNode.putUncachedAssumingStableStorage(map, 1L, 1, "one");
        assertEquals(1L, PopNodeGen.getUncached().execute(null, map)[0]);

        // Reusing a dummy bucket still consumes the remaining insertion budget.
        ObjectHashMap result = PutNode.putUncachedAssumingStableStorage(map, 1L, 1, "one again");
        Assert.assertSame(map, result);
        assertEquals(1L, result.getKey(1));
        assertEquals(1L, PopNodeGen.getUncached().execute(null, map)[0]);

        result = PutNode.putUncachedAssumingStableStorage(map, 3L, 3, "three");
        Assert.assertNotSame(map, result);
        assertEquals(3L, result.getKey(1));
    }

    @Test
    public void testInsertCompactsAfterDeletionAndPops() {
        // The probe path for hash zero in a 16-bucket table.
        long[] keys = {0, 1, 6, 15, 12, 13, 2, 11, 8, 9};
        ObjectHashMap map = EconomicMapStorage.create(keys.length);
        for (long key : keys) {
            map = PutNode.putUncachedAssumingStableStorage(map, key, key, key);
        }
        RemoveNodeGen.getUncached().executeAssumingStableStorage(null, null, map, 1L, 1);
        for (int i = keys.length - 1; i > 2; i--) {
            PopNodeGen.getUncached().execute(null, map);
        }

        // One dense hole remains, and the popped entries still contribute sparse dummies.
        ObjectHashMap result = PutNode.putUncachedAssumingStableStorage(map, 16L, 16, 16L);
        Assert.assertNotSame(map, result);
        assertEquals(0L, result.getKey(0));
        assertEquals(6L, result.getKey(1));
        assertEquals(16L, result.getKey(2));
    }

    @Test
    public void testSetBulkSubtractionCompactsIteration() {
        for (String operation : new String[]{"s.difference_update(removed)", "s -= removed"}) {
            context.eval("python", """
                            s = set(range(1024))
                            removed = set(range(1023))
                            """);
            context.eval("python", operation);
            PSet set = (PSet) unwrap(context.eval("python", "s"));
            HashingStorage storage = set.getDictStorage();
            HashingStorageIterator iterator = HashingStorageGetIterator.executeUncached(storage);
            assertTrue(HashingStorageIteratorNext.executeUncached(storage, iterator));
            assertEquals(0, iterator.getState());
            assertFalse(HashingStorageIteratorNext.executeUncached(storage, iterator));
        }
    }

    @Test
    public void testPutFindsKeyInsertedDuringComparisonWithEarlierDummy() {
        Object deleted = unwrap(context.eval("python", "object()"));
        Value collidingKey = newComparisonKey();
        Object colliding = unwrap(collidingKey);
        Object key = unwrap(context.eval("python", "object()"));
        ObjectHashMap map = EconomicMapStorage.create(4);
        Assert.assertSame(map, PutNode.putUncachedAssumingStableStorage(map, deleted, 1, "deleted"));
        Assert.assertSame(map, PutNode.putUncachedAssumingStableStorage(map, colliding, 1, "colliding"));
        RemoveNodeGen.getUncached().executeAssumingStableStorage(null, null, map, deleted, 1);

        setComparisonCallback(collidingKey, () -> Assert.assertSame(map, PutNode.putUncachedAssumingStableStorage(map, key, 1, "inserted")));
        Assert.assertSame(map, PutNode.putUncachedAssumingStableStorage(map, key, 1, "updated"));
        assertTrue(collidingKey.getMember("on_compare").isNull());
        assertEquals(2, map.size());
        assertEquals("colliding", GetNodeGen.getUncached().executeAssumingStableStorage(null, null, map, colliding, 1));
        assertArrayEquals(new Object[]{key, "updated"}, PopNodeGen.getUncached().execute(null, map));
    }

    @Test
    public void testInsertDoesNotReopenTrimmedHoles() {
        ObjectHashMap map = EconomicMapStorage.create(9);
        for (long i = 0; i < 9; i++) {
            map = PutNode.putUncachedAssumingStableStorage(map, i, i, i);
        }
        RemoveNodeGen.getUncached().executeAssumingStableStorage(null, null, map, 8L, 8);
        assertEquals(7L, PopNodeGen.getUncached().execute(null, map)[0]);

        Assert.assertSame(map, PutNode.putUncachedAssumingStableStorage(map, 9L, 9, 9L));
        assertEquals(9L, map.getKey(7));
    }

    @Test
    public void testRemoveWithPopAndReinsertDuringComparison() {
        Value comparisonKey = newComparisonKey();
        Object key = unwrap(comparisonKey);
        Object probe = unwrap(context.eval("python", "object()"));
        ObjectHashMap map = PutNode.putUncachedAssumingStableStorage(EconomicMapStorage.create(4), key, 1, "original");

        comparisonKey.putMember("equal", true);
        setComparisonCallback(comparisonKey, () -> {
            assertEquals(key, PopNodeGen.getUncached().execute(null, map)[0]);
            Assert.assertSame(map, PutNode.putUncachedAssumingStableStorage(map, key, 1, "reinserted"));
        });
        assertEquals("reinserted", RemoveNodeGen.getUncached().executeAssumingStableStorage(null, null, map, probe, 1));
        ObjectHashMap result = PutNode.putUncachedAssumingStableStorage(map, key, 1, "updated");
        assertEquals(1, result.size());
        assertArrayEquals(new Object[]{key, "updated"}, PopNodeGen.getUncached().execute(null, result));
    }

    @Test
    public void testEnsureCapacity() {
        MapReference map = new MapReference();
        LinkedHashMap<Long, Object> expected = new LinkedHashMap<>();
        map.ensureCapacity(0);
        assertEqual("empty reservation", expected, map);

        map.ensureCapacity(32);
        for (long key = 0; key < 32; key++) {
            Object value = newValue();
            put(map, key, getKeyHash(key), value);
            expected.put(key, value);
        }
        map.ensureCapacity(map.size());
        map.ensureCapacity(33);
        assertEqual("reservation within existing capacity", expected, map);

        removeValues(map, expected, new Random(42), 4);
        map.ensureCapacity(map.size());
        map.ensureCapacity(map.size() + 20);
        assertEqual("reservation after deletion", expected, map);
        for (long key = 32; key < 52; key++) {
            Object value = newValue();
            put(map, key, getKeyHash(key), value);
            expected.put(key, value);
        }
        assertEqual("insertions after reservation", expected, map);

        MapReference fullMap = new MapReference();
        Object value = newValue();
        put(fullMap, 0L, getKeyHash(0L), value);
        LinkedHashMap<Long, Object> singleEntry = new LinkedHashMap<>();
        singleEntry.put(0L, value);
        // Clamp speculative capacity, including requests exceeding Integer.MAX_VALUE.
        fullMap.ensureCapacity((long) fullMap.size() + Integer.MAX_VALUE);
        assertEqual("bounded reservation", singleEntry, fullMap);
    }

    @Test
    public void testPopTrimsDeletedTail() {
        MapReference map = new MapReference();
        map.storage = EconomicMapStorage.create(64);
        for (long key = 0; key < 64; key++) {
            put(map, key, getKeyHash(key), newValue());
        }
        remove(map, 1L, getKeyHash(1L));
        while (map.size() > 2) {
            PopNodeGen.getUncached().execute(null, map.storage);
        }

        HashingStorageIterator forward = HashingStorageGetIterator.executeUncached(map.storage);
        assertTrue(HashingStorageIteratorNext.executeUncached(map.storage, forward));
        assertEquals(0, forward.getState());
        assertTrue(HashingStorageIteratorNext.executeUncached(map.storage, forward));
        assertEquals(2, forward.getState());
        assertFalse(HashingStorageIteratorNext.executeUncached(map.storage, forward));
        assertEquals(3, forward.getState());

        HashingStorageIterator backward = HashingStorageGetReverseIterator.executeUncached(map.storage);
        assertTrue(HashingStorageIteratorNext.executeUncached(map.storage, backward));
        assertEquals(2, backward.getState());
        assertTrue(HashingStorageIteratorNext.executeUncached(map.storage, backward));
        assertEquals(0, backward.getState());
        assertFalse(HashingStorageIteratorNext.executeUncached(map.storage, backward));
    }

    @Test
    public void testCollisionsByPuttingManyKeysWithSameHash() {
        MapReference map = new MapReference();
        LinkedHashMap<DictKey, Object> expected = new LinkedHashMap<>();
        for (int i = 0; i < 100; i++) {
            DictKey key = new DictKey(42);
            Object value = newValue();
            expected.put(key, value);
            put(map, key, 42, value);
            assertEqual(i, expected, map);
        }
        for (int i = 0; i < 55; i++) {
            DictKey key = expected.keySet().stream().skip(22).findFirst().get();
            expected.remove(key);
            remove(map, key, 42);
            assertEqual(i, expected, map);
        }
        for (int i = 0; i < 10; i++) {
            DictKey key = expected.keySet().stream().skip(10 + i).findFirst().get();
            Object value = newValue();
            expected.put(key, value);
            put(map, key, 42, value);
            assertEqual(i, expected, map);
        }
    }

    @Test
    public void testCollisionsByPuttingAndRemovingTheSameKey() {
        MapReference map = new MapReference();
        LinkedHashMap<DictKey, Object> expected = new LinkedHashMap<>();
        DictKey key = new DictKey(42);
        for (int i = 0; i < 100; i++) {
            Object value = newValue();
            put(map, key, 42, value);
            expected.put(key, value);
            assertEqual(i, expected, map);

            remove(map, key, 42);
            expected.remove(key);
            assertEqual(i, expected, map);
        }
    }

    @Test
    public void testCollisionsByPuttingAndRemovingTheSameKeys() {
        MapReference map = new MapReference();
        LinkedHashMap<DictKey, Object> expected = new LinkedHashMap<>();
        DictKey[] keys = new DictKey[]{new DictKey(42), new DictKey(1)};
        for (int i = 0; i < 100; i++) {
            Object value = newValue();
            final DictKey toPut = keys[i % keys.length];
            put(map, toPut, toPut.hash, value);
            expected.put(toPut, value);
            assertEqual(i, expected, map);

            final DictKey toRemove = keys[(i + 1) % keys.length];
            remove(map, toRemove, toRemove.hash);
            expected.remove(toRemove);
            assertEqual(i, expected, map);
        }
    }

    @Test
    public void testLongHashMapStressTest() {
        MapReference map = new MapReference();

        // put/remove many random (with fixed seed) keys, check consistency against LinkedHashMap
        testBasics(map);
        removeAll(map);
        testBasics(map);

        // Basic tests of other methods
        Object[] oldKeys = keysToArray(map);

        MapReference copy = copyMap(map);
        assertEquals(map.size(), copy.size());
        for (Object key : oldKeys) {
            assertEquals(key.toString(), //
                            get(map, key, getKeyHash(key)), //
                            get(copy, key, getKeyHash(key)));
        }

        map.clear();
        assertEquals(0, map.size());
        for (Object key : oldKeys) {
            assertNull(key.toString(), get(map, key, getKeyHash(key)));
        }
    }

    private static void testBasics(MapReference map) {
        LinkedHashMap<Long, Object> expected = new LinkedHashMap<>();
        Random rand = new Random(42);

        putValues(map, expected, rand, 100);
        removeValues(map, expected, rand, 33);
        putValues(map, expected, rand, 44);
        overrideValues(map, expected, rand, 55);
        removeValues(map, expected, rand, 66);
        overrideValues(map, expected, rand, 11);
        putValues(map, expected, rand, 22);

        removeAll(map, expected);

        putValues(map, expected, rand, 50);
        removeValues(map, expected, rand, 33);
        overrideValues(map, expected, rand, 10);

        putValues(map, expected, rand, 300);
        removeValues(map, expected, rand, 10);
        overrideValues(map, expected, rand, 10);

        putValues(map, expected, rand, 50);
        popValues(map, expected, 30);
        putValues(map, expected, rand, 20);
        popValues(map, expected, 40);
    }

    private static void popValues(MapReference map, LinkedHashMap<Long, Object> expected, int count) {
        var keys = expected.keySet().stream().toList().reversed().stream().limit(count).toArray(Long[]::new);
        for (int i = 0; i < keys.length; i++) {
            Long key = keys[i];
            Object[] popped = PopNodeGen.getUncached().execute(null, map.storage);
            Assert.assertEquals(Integer.toString(i), key, popped[0]);
            Assert.assertEquals(Integer.toString(i), expected.get(key), popped[1]);
            expected.remove(key);
            assertEqual(i, expected, map);
        }
    }

    private static void removeAll(MapReference map) {
        ArrayList<Long> keys = new ArrayList<>();
        for (Object key : keysToArray(map)) {
            keys.add((Long) key);
        }
        for (Long key : keys) {
            remove(map, key, PyObjectHashNode.hash(key));
            assertNull(get(map, key, PyObjectHashNode.hash(key)));
        }
    }

    private static void removeAll(MapReference map, LinkedHashMap<Long, Object> expected) {
        for (Long key : expected.keySet().toArray(new Long[0])) {
            remove(map, key, PyObjectHashNode.hash(key));
            expected.remove(key);
            assertEqual(Long.toString(key), expected, map);
        }
    }

    private static void removeValues(MapReference map, LinkedHashMap<Long, Object> expected, Random rand, int count) {
        for (int i = 0; i < count; i++) {
            int index = rand.nextInt(expected.size() - 1);
            long key = expected.keySet().stream().skip(index).findFirst().get();
            remove(map, key, PyObjectHashNode.hash(key));
            expected.remove(key);
            assertEqual(i, expected, map);
        }
    }

    private static void overrideValues(MapReference map, LinkedHashMap<Long, Object> expected, Random rand, int count) {
        for (int i = 0; i < count; i++) {
            Object value = newValue();
            int index = rand.nextInt(expected.size() - 1);
            long key = expected.keySet().stream().skip(index).findFirst().get();
            put(map, key, PyObjectHashNode.hash(key), value);
            expected.put(key, value);
            assertEqual(i, expected, map);
        }
    }

    private static void putValues(MapReference map, LinkedHashMap<Long, Object> expected, Random rand, int count) {
        for (int i = 0; i < count; i++) {
            Object value = newValue();
            long key = rand.nextLong();
            put(map, key, PyObjectHashNode.hash(key), value);
            expected.put(key, value);
            assertEqual(i, expected, map);
        }
    }

    static <T> void assertEqual(int iter, LinkedHashMap<T, Object> expected, MapReference actual) {
        assertEqual(Integer.toString(iter), expected, actual);
    }

    static <T> void assertEqual(String message, LinkedHashMap<T, Object> expected, MapReference actual) {
        assertEquals(message, expected.size(), actual.size());

        // Check getEntries and build array of keys/values
        MapCursor it = actual.getEntries();
        ArrayList<ObjectHashMap.DictKey> keys = new ArrayList<>();
        ArrayList<Object> valuesList = new ArrayList<>();
        for (T key : expected.keySet()) {
            Assert.assertTrue(message + "; the actual is shorter ", it.advance());

            assertEquals(message, key, it.getKey().getValue());
            long hash = getKeyHash(key);
            assertEquals(message + "; hash in DictKey: " + key, hash, it.getKey().getPythonHash());

            Object expectedVal = expected.get(key);
            Object actualVal = get(actual, key, hash);
            assertEquals(message + "; value under key: " + key, expectedVal, actualVal);
            assertEquals(message + "; value in DictKey: " + key, expectedVal, it.getValue());

            keys.add(it.getKey());
            valuesList.add(it.getValue());
        }
        Assert.assertFalse(message + "; the actual is longer", it.advance());

        // Using the array of keys/values, check other methods
        List<Object> keysValues = keys.stream().map(ObjectHashMap.DictKey::getValue).collect(Collectors.toList());
        assertArrayEquals(message, keysValues.toArray(), keysToArray(actual));

        List<Object> keysValuesReversed = new ArrayList<>(keysValues);
        Collections.reverse(keysValuesReversed);
        assertArrayEquals(message, keysValuesReversed.toArray(), reverseKeysToArray(actual));

        EconomicMapStorage storage = toEconomicMapStorage(actual);
        int[] size = new int[]{0};
        HashingStorageForEach.executeUncachedWithFixedStorage(storage, new HashingStorageForEachCallback<>() {
            @Override
            public Object execute(Frame frame, Node inliningTarget, HashingStorage s, HashingStorageIterator cbIt, Object accumulator) {
                Object key = HashingStorageIteratorKey.executeUncached(s, cbIt);
                assertTrue(key.toString(), expected.containsKey(key));
                size[0]++;
                return null;
            }
        }, null);
        assertEquals(expected.size(), size[0]);
    }

    private static Object[] keysToArray(MapReference m) {
        EconomicMapStorage s = toEconomicMapStorage(m);
        return iteratorToArray(s, HashingStorageGetIterator.executeUncached(s));
    }

    private static Object[] reverseKeysToArray(MapReference m) {
        EconomicMapStorage s = toEconomicMapStorage(m);
        return iteratorToArray(s, HashingStorageGetReverseIterator.executeUncached(s));
    }

    private static Object[] iteratorToArray(HashingStorage s, HashingStorageIterator it) {
        ArrayList<Object> result = new ArrayList<>();
        while (HashingStorageIteratorNext.executeUncached(s, it)) {
            result.add(HashingStorageIteratorKey.executeUncached(s, it));
        }
        return result.toArray();
    }

    private static int valueCounter = 0;

    private static MapReference copyMap(MapReference original) {
        MapReference copy = new MapReference();
        copy.storage = EconomicMapStorage.create(original.size());
        MapCursor cursor = original.getEntries();
        while (cursor.advance()) {
            put(copy, cursor.getKey().getValue(), cursor.getKey().getPythonHash(), cursor.getValue());
        }
        return copy;
    }

    private static EconomicMapStorage toEconomicMapStorage(MapReference map) {
        EconomicMapStorage storage = EconomicMapStorage.create(map.size());
        MapCursor cursor = map.getEntries();
        while (cursor.advance()) {
            storage = (EconomicMapStorage) PutNode.putUncachedAssumingStableStorage(storage, cursor.getKey().getValue(), cursor.getKey().getPythonHash(), cursor.getValue());
        }
        return storage;
    }

    public static Object newValue() {
        return "Val: " + (valueCounter++);
    }

    private static long getKeyHash(Object key) {
        return key instanceof Long ? PyObjectHashNode.hash((Long) key) : ((DictKey) key).hash;
    }

    private static Object get(MapReference map, Object key, long hash) {
        return GetNodeGen.getUncached().executeAssumingStableStorage(null, null, map.storage, key, hash);
    }

    private static void remove(MapReference map, Object key, long hash) {
        RemoveNodeGen.getUncached().executeAssumingStableStorage(null, null, map.storage, key, hash);
    }

    private static void put(MapReference map, Object key, long hash, Object value) {
        map.storage = PutNode.putUncachedAssumingStableStorage(map.storage, key, hash, value);
    }
}
