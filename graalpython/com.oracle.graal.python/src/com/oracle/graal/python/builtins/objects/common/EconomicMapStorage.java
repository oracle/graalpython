/*
 * Copyright (c) 2018, 2026, Oracle and/or its affiliates. All rights reserved.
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
import static com.oracle.graal.python.util.PythonUtils.toTruffleStringUncached;

import java.util.LinkedHashMap;
import java.util.Map.Entry;

import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.SpecializedSetStringKey;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap.DictKey;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap.MapCursor;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap.PutNode;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedLoopConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleString.HashCodeNode;

public class EconomicMapStorage extends ObjectHashMap {
    public static EconomicMapStorage create() {
        return new EconomicMapStorage();
    }

    public static EconomicMapStorage createWithSideEffects() {
        return new EconomicMapStorage(4);
    }

    public static EconomicMapStorage create(int initialCapacity) {
        return new EconomicMapStorage(initialCapacity);
    }

    private EconomicMapStorage(int initialCapacity) {
        super(initialCapacity);
    }

    /** Takes ownership of the array; callers must not use it after this call. */
    public static EconomicMapStorage fromStringEntries(Object[] entries, int entryCount, TruffleString.HashCodeNode hashCodeNode, TruffleString.EqualNode equalNode) {
        return new EconomicMapStorage(entries, entryCount, hashCodeNode, equalNode);
    }

    private EconomicMapStorage(Object[] entries, int entryCount, TruffleString.HashCodeNode hashCodeNode, TruffleString.EqualNode equalNode) {
        super(entries, entryCount, hashCodeNode, equalNode);
    }

    private EconomicMapStorage() {
        this(4);
    }

    private EconomicMapStorage(EconomicMapStorage original) {
        super(original);
    }

    @TruffleBoundary
    public static EconomicMapStorage create(LinkedHashMap<String, Object> map) {
        EconomicMapStorage result = new EconomicMapStorage(map.size());
        return putAllUncached(map, result);
    }

    public static EconomicMapStorage createGeneric(LinkedHashMap<Object, Object> map) {
        CompilerAsserts.neverPartOfCompilation();
        EconomicMapStorage result = new EconomicMapStorage(map.size());
        return putAllUncachedGeneric(map, result);
    }

    @Override
    protected EconomicMapStorage newEmptyGeneration(int capacity) {
        return new EconomicMapStorage(capacity, true);
    }

    private EconomicMapStorage(int capacity, boolean forRebuild) {
        super(capacity, forRebuild);
    }

    @Override
    public EconomicMapStorage ensureCapacity(long capacity) {
        return (EconomicMapStorage) super.ensureCapacity(capacity);
    }

    @Override
    public EconomicMapStorage clear() {
        return (EconomicMapStorage) super.clear();
    }

    public int length() {
        return size();
    }

    static boolean advance(MapCursor cursor) {
        return cursor.advance();
    }

    static DictKey getDictKey(MapCursor cursor) {
        return cursor.getKey();
    }

    static Object getKey(MapCursor cursor) {
        return getDictKey(cursor).getValue();
    }

    static Object getValue(MapCursor cursor) {
        return cursor.getValue();
    }

    public HashingStorage copy() {
        return new EconomicMapStorage(this);
    }

    protected void setValueForAllKeys(VirtualFrame frame, Node inliningTarget, Object value, ObjectHashMap.PutNode putNode, InlinedLoopConditionProfile loopProfile) {
        MapCursor cursor = getEntries();
        final int size = size();
        loopProfile.profileCounted(inliningTarget, size);
        LoopNode.reportLoopCount(putNode, size);
        while (loopProfile.inject(inliningTarget, advance(cursor))) {
            cursor.setValue(value);
        }
    }

    @TruffleBoundary
    public EconomicMapStorage putUncachedAssumingStableStorage(TruffleString key, Object value) {
        return (EconomicMapStorage) PutNode.putUncachedAssumingStableStorage(this, key, PyObjectHashNode.hash(key, HashCodeNode.getUncached()), value);
    }

    @TruffleBoundary
    public EconomicMapStorage putUncachedAssumingStableStorage(Object key, Object value) {
        return (EconomicMapStorage) PutNode.putUncachedAssumingStableStorage(this, key, PyObjectHashNode.executeUncached(key), value);
    }

    @TruffleBoundary
    public EconomicMapStorage putUncachedAssumingStableStorage(Object key, long hash, Object value) {
        return (EconomicMapStorage) PutNode.putUncachedAssumingStableStorage(this, key, hash, value);
    }

    @TruffleBoundary
    public EconomicMapStorage putUncachedAssumingStableStorage(int key, Object value) {
        return (EconomicMapStorage) PutNode.putUncachedAssumingStableStorage(this, key, PyObjectHashNode.hash(key), value);
    }

    @TruffleBoundary
    public EconomicMapStorage putUncachedAssumingStableStorage(String key, Object value) {
        TruffleString ts = toTruffleStringUncached(key);
        return putUncachedAssumingStableStorage(ts, value);
    }

    private static EconomicMapStorage putAllUncached(LinkedHashMap<String, Object> map, EconomicMapStorage result) {
        CompilerAsserts.neverPartOfCompilation();
        for (Entry<String, Object> entry : map.entrySet()) {
            result = result.putUncachedAssumingStableStorage(TruffleString.fromJavaStringUncached(entry.getKey(), TS_ENCODING), entry.getValue());
        }
        return result;
    }

    private static EconomicMapStorage putAllUncachedGeneric(LinkedHashMap<Object, Object> map, EconomicMapStorage result) {
        CompilerAsserts.neverPartOfCompilation();
        for (Entry<Object, Object> entry : map.entrySet()) {
            result = result.putUncachedAssumingStableStorage(entry.getKey(), entry.getValue());
        }
        return result;
    }

    @Override
    public String toString() {
        CompilerAsserts.neverPartOfCompilation();
        StringBuilder builder = new StringBuilder();
        builder.append("map(size=").append(length()).append(", {");
        String sep = "";
        MapCursor cursor = getEntries();
        int i = 0;
        while (advance(cursor)) {
            i++;
            if (i >= 100) {
                builder.append("...");
                break;
            }
            builder.append(sep);
            builder.append("(").append(getKey(cursor)).append(",").append(getValue(cursor)).append(")");
            sep = ",";
        }
        builder.append("})");
        return builder.toString();
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class EconomicMapSetStringKey extends SpecializedSetStringKey {
        @Specialization
        static EconomicMapStorage doIt(Node inliningTarget, HashingStorage self, TruffleString key, Object value,
                        @Cached PyObjectHashNode hashNode,
                        @Cached ObjectHashMap.PutNode putNode) {
            return (EconomicMapStorage) putNode.putAssumingStableStorage(null, inliningTarget, (EconomicMapStorage) self, key, hashNode.execute(null, inliningTarget, key), value);
        }
    }
}
