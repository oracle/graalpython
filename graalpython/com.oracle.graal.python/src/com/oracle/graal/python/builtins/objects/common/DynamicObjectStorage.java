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

import static com.oracle.graal.python.nodes.truffle.TruffleStringMigrationHelpers.assertNoJavaString;

import java.util.Iterator;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.bytes.PBytes;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.SpecializedSetStringKey;
import com.oracle.graal.python.builtins.objects.common.PHashingCollection.StorageChangedException;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.object.ObjectBuiltins;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.str.StringBuiltins;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.TpSlots.GetObjectSlotsNode;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.lib.PyObjectRichCompareBool;
import com.oracle.graal.python.lib.PyUnicodeCheckNode;
import com.oracle.graal.python.nodes.HiddenAttr;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.attributes.ReadAttributeFromPythonObjectNode;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.nodes.ExplodeLoop;
import com.oracle.truffle.api.nodes.ExplodeLoop.LoopExplosionKind;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.DynamicObject;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

/**
 * This storage keeps a reference to the MRO when used for a type dict. Writing to this storage will
 * cause the appropriate <it>attribute final</it> assumptions to be invalidated.
 * <p/>
 * This storage may wrap a {@link PythonObject}; in that case the storage and the object can be
 * used interchangeably. If the storage is transformed to other storage, or for some other reason
 * requires that all accesses are routed through the {@link DynamicObjectStorage}, then the
 * {@link PythonObject}'s {@link Shape} flags must be updated to include
 * {@link PythonObject#HAS_MATERIALIZED_DICT}.
 */
public final class DynamicObjectStorage extends HashingStorage {
    public static final int SIZE_THRESHOLD = 100;
    public static final int EXPLODE_LOOP_SIZE_LIMIT = 16;

    final DynamicObject store;
    int cachedLength = -1;

    static final class Store extends DynamicObject {
        public Store(Shape shape) {
            super(shape);
        }
    }

    public DynamicObjectStorage(PythonLanguage lang) {
        this(new Store(lang.getEmptyShape()));
    }

    public DynamicObjectStorage(DynamicObject store) {
        this.store = store;
    }

    public DynamicObject getStore() {
        return store;
    }

    protected static Object[] keyArray(DynamicObjectStorage self) {
        return DynamicObject.GetKeyArrayNode.getUncached().execute(self.store);
    }

    @GenerateUncached
    // This is only used in HashingStorageNodes and there it is better to have an indirection to
    // save memory if the storage is not DOM
    @GenerateInline(false)
    @GenerateCached
    @ImportStatic(DynamicObjectStorage.class)
    public abstract static class LengthNode extends Node {

        public abstract int execute(DynamicObjectStorage storage);

        @Specialization(guards = "self.cachedLength >= 0")
        static int cachedLength(DynamicObjectStorage self) {
            assert !PythonOptions.detailedAssertionsEnabled() || self.cachedLength == actualLength(self) : "stale DynamicObjectStorage length";
            return self.cachedLength;
        }

        @TruffleBoundary
        private static int actualLength(DynamicObjectStorage self) {
            int len = 0;
            ReadAttributeFromPythonObjectNode readNode = ReadAttributeFromPythonObjectNode.getUncached();
            for (Object key : keyArray(self)) {
                len = incrementLen(self, readNode, len, key);
            }
            return len;
        }

        @Specialization(guards = {"self.cachedLength < 0", "hasNoDeletedProperties(self)"})
        static int shapeLength(DynamicObjectStorage self) {
            return cacheLength(self, self.store.getShape().getPropertyCount());
        }

        static boolean hasNoDeletedProperties(DynamicObjectStorage self) {
            return self.store instanceof PythonManagedClass && (self.store.getShape().getFlags() & PythonObject.HAS_NO_VALUE_PROPERTIES) == 0;
        }

        private static int cacheLength(DynamicObjectStorage self, int length) {
            self.cachedLength = length;
            return length;
        }

        @Specialization(guards = {"self.cachedLength < 0", "!hasNoDeletedProperties(self)", "cachedShape == self.store.getShape()", "keys.length < EXPLODE_LOOP_SIZE_LIMIT"}, limit = "2")
        @ExplodeLoop
        static int cachedLen(DynamicObjectStorage self,
                        @SuppressWarnings("unused") @Cached("self.store.getShape()") Shape cachedShape,
                        @Cached(value = "keyArray(self)", dimensions = 1) Object[] keys,
                        @Shared @Cached(inline = false) ReadAttributeFromPythonObjectNode readNode) {
            int len = 0;
            for (Object key : keys) {
                len = incrementLen(self, readNode, len, key);
            }
            return cacheLength(self, len);
        }

        @Specialization(guards = {"self.cachedLength < 0", "!hasNoDeletedProperties(self)"}, replaces = "cachedLen")
        static int length(DynamicObjectStorage self,
                        @Bind Node inliningTarget,
                        @Shared @Cached(inline = false) ReadAttributeFromPythonObjectNode readNode,
                        @Cached DynamicObject.GetKeyArrayNode keyArrayNode) {
            Object[] keys = keyArrayNode.execute(self.store);
            int len = 0;
            for (Object key : keys) {
                len = incrementLen(self, readNode, len, key);
            }
            LoopNode.reportLoopCount(inliningTarget, keys.length);
            return cacheLength(self, len);
        }

        private static boolean hasStringKey(DynamicObjectStorage self, TruffleString key, ReadAttributeFromPythonObjectNode readNode) {
            return readNode.execute(self.store, key, PNone.NO_VALUE) != PNone.NO_VALUE;
        }

        private static int incrementLen(DynamicObjectStorage self, ReadAttributeFromPythonObjectNode readNode, int len, Object key) {
            key = assertNoJavaString(key);
            if (key instanceof TruffleString) {
                if (hasStringKey(self, (TruffleString) key, readNode)) {
                    return len + 1;
                }
            }
            return len;
        }
    }

    /**
     * Returns a {@link TruffleString} for direct lookup, {@link PNone#NO_VALUE} for a definite
     * miss that can skip hashing, and {@code null} if Python hashing and equality are needed.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    abstract static class NormalizeStringKeyNode extends Node {
        abstract Object execute(Node inliningTarget, Object key);

        @Specialization
        static TruffleString doManaged(Node inliningTarget, PString key,
                        @Exclusive @Cached GetObjectSlotsNode getSlots,
                        @Exclusive @Cached CastToTruffleStringNode cast) {
            if (PGuards.isBuiltinPString(key)) {
                return cast.castKnownString(inliningTarget, key);
            }
            return getWithBuiltinSlots(inliningTarget, key, getSlots, cast);
        }

        @Specialization
        static TruffleString doNative(Node inliningTarget, PythonAbstractNativeObject key,
                        @Exclusive @Cached GetObjectSlotsNode getSlots,
                        @Exclusive @Cached CastToTruffleStringNode cast) {
            if (PyUnicodeCheckNode.doNative(key)) {
                return getWithBuiltinSlots(inliningTarget, key, getSlots, cast);
            }
            return null;
        }

        private static TruffleString getWithBuiltinSlots(Node inliningTarget, Object key,
                        GetObjectSlotsNode getSlots, CastToTruffleStringNode cast) {
            TpSlots slots = getSlots.execute(inliningTarget, key);
            if (slots.tp_hash() == StringBuiltins.SLOTS.tp_hash() && slots.tp_richcmp() == StringBuiltins.SLOTS.tp_richcmp()) {
                return cast.castKnownString(inliningTarget, key);
            }
            return null;
        }

        @Specialization
        static PNone doInt(@SuppressWarnings("unused") int key) {
            return PNone.NO_VALUE;
        }

        @Specialization
        static PNone doLong(@SuppressWarnings("unused") long key) {
            return PNone.NO_VALUE;
        }

        @Specialization
        static PNone doBoolean(@SuppressWarnings("unused") boolean key) {
            return PNone.NO_VALUE;
        }

        @Specialization
        static PNone doDouble(@SuppressWarnings("unused") double key) {
            return PNone.NO_VALUE;
        }

        @Specialization
        static PNone doNone(@SuppressWarnings("unused") PNone key) {
            return PNone.NO_VALUE;
        }

        @Specialization(guards = "isBuiltinPInt(obj)")
        static Object doPInt(@SuppressWarnings("unused") PInt obj) {
            return PNone.NO_VALUE;
        }

        @Specialization(guards = "isBuiltinBytes(obj)")
        static Object doBytes(@SuppressWarnings("unused") PBytes obj) {
            return PNone.NO_VALUE;
        }

        @Specialization(guards = "!isString(obj)")
        static Object doPythonObject(Node inliningTarget, PythonObject obj,
                        @Exclusive @Cached GetObjectSlotsNode getSlots) {
            TpSlots slots = getSlots.execute(inliningTarget, obj);
            if (slots.tp_hash() == ObjectBuiltins.SLOTS.tp_hash() && slots.tp_richcmp() == ObjectBuiltins.SLOTS.tp_richcmp()) {
                return PNone.NO_VALUE;
            }
            return null;
        }

        @Fallback
        static Object doOther(@SuppressWarnings("unused") Object key) {
            return null;
        }
    }

    @SuppressWarnings("unused")
    @ImportStatic({PGuards.class, DynamicObjectStorage.class})
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class GetItemNode extends Node {
        /**
         * Direct string lookup ignores {@code keyHash}. The generic lookup computes the hash
         * if {@code keyHash} equals {@code -1}. Pass the owner when the lookup must follow
         * storage replacements caused by Python callbacks.
         */
        abstract Object execute(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, long keyHash, PHashingCollection owner) throws StorageChangedException;

        public static Object executeSlowPath(DynamicObjectStorage storage, TruffleString key, Object defaultValue) {
            return DynamicObject.GetNode.getUncached().execute(storage.store, key, defaultValue);
        }

        @Specialization
        static Object string(Node inliningTarget, DynamicObjectStorage self, TruffleString key, @SuppressWarnings("unused") long keyHash, @SuppressWarnings("unused") PHashingCollection owner,
                        @Exclusive @Cached ReadAttributeFromPythonObjectNode readKey,
                        @Exclusive @Cached InlinedConditionProfile noValueProfile) {
            return string(inliningTarget, self, key, readKey, noValueProfile);
        }

        public static Object string(Node inliningTarget, DynamicObjectStorage self, TruffleString key, ReadAttributeFromPythonObjectNode readKey, InlinedConditionProfile noValueProfile) {
            Object result = readKey.execute(inliningTarget, self.store, key, PNone.NO_VALUE);
            return noValueProfile.profile(inliningTarget, result == PNone.NO_VALUE) ? null : result;
        }

        @Fallback
        @InliningCutoff
        static Object otherKey(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, long keyHash, PHashingCollection owner,
                        @Cached NormalizeStringKeyNode normalizeStringKeyNode,
                        @Exclusive @Cached ReadAttributeFromPythonObjectNode readKey,
                        @Exclusive @Cached InlinedConditionProfile noValueProfile,
                        @Cached(inline = false) GetItemNoStringKeyNode getItemNoStringKeyNode) throws StorageChangedException {
            // Avoid an O(n) scan when the builtin slots determine how the key matches.
            Object match = normalizeStringKeyNode.execute(inliningTarget, key);
            if (match instanceof TruffleString string) {
                return string(inliningTarget, self, string, readKey, noValueProfile);
            }
            if (match == PNone.NO_VALUE) {
                return null;
            }
            return getItemNoStringKeyNode.execute(frame, self, key, keyHash, owner);
        }

        @GenerateInline(false)
        @GenerateUncached
        @ImportStatic({PGuards.class, DynamicObjectStorage.class})
        abstract static class GetItemNoStringKeyNode extends Node {
            public abstract Object execute(Frame frame, DynamicObjectStorage self, Object key, long keyHash, PHashingCollection owner) throws StorageChangedException;

            @Specialization(guards = {"cachedShape == self.store.getShape()", "keyList.length < EXPLODE_LOOP_SIZE_LIMIT"}, limit = "1")
            @ExplodeLoop(kind = LoopExplosionKind.FULL_UNROLL_UNTIL_RETURN)
            static Object notString(Frame frame, DynamicObjectStorage self, Object key, long hashIn, PHashingCollection owner,
                            @Bind Node inliningTarget,
                            @Shared("readKey") @Cached(inline = false) ReadAttributeFromPythonObjectNode readKey,
                            @Exclusive @Cached("self.store.getShape()") Shape cachedShape,
                            @Exclusive @Cached(value = "keyArray(self)", dimensions = 1) Object[] keyList,
                            @Shared("eqNode") @Cached PyObjectRichCompareBool eqNode,
                            @Shared("hashNode") @Cached PyObjectHashNode hashNode,
                            @Shared("noValueProfile") @Cached InlinedConditionProfile noValueProfile) throws StorageChangedException {
                long hash = hashIn == -1 ? hashNode.execute(frame, inliningTarget, key) : hashIn;
                if (owner != null) {
                    owner.checkStorage(self);
                }
                for (Object currentKey : keyList) {
                    if (currentKey instanceof TruffleString) {
                        long keyHash = hashNode.execute(frame, inliningTarget, currentKey);
                        if (keyHash == hash) {
                            boolean equal = eqNode.executeEq(frame, inliningTarget, key, currentKey);
                            if (owner != null) {
                                owner.checkStorage(self);
                            }
                            if (equal) {
                                return string(inliningTarget, self, (TruffleString) currentKey, -1, owner, readKey, noValueProfile);
                            }
                        }
                    }
                }
                return null;
            }

            @Specialization(replaces = "notString")
            static Object notStringLoop(Frame frame, DynamicObjectStorage self, Object key, long hashIn, PHashingCollection owner,
                            @Bind Node inliningTarget,
                            @Shared("readKey") @Cached(inline = false) ReadAttributeFromPythonObjectNode readKey,
                            @Shared("eqNode") @Cached PyObjectRichCompareBool eqNode,
                            @Shared("hashNode") @Cached PyObjectHashNode hashNode,
                            @Shared("noValueProfile") @Cached InlinedConditionProfile noValueProfile) throws StorageChangedException {
                long hash = hashIn == -1 ? hashNode.execute(frame, inliningTarget, key) : hashIn;
                if (owner != null) {
                    owner.checkStorage(self);
                }
                Iterator<Object> keys = getKeysIterator(self.store.getShape());
                while (hasNext(keys)) {
                    Object currentKey = getNext(keys);
                    if (currentKey instanceof TruffleString) {
                        long keyHash = hashNode.execute(frame, inliningTarget, currentKey);
                        if (keyHash == hash) {
                            boolean equal = eqNode.executeEq(frame, inliningTarget, key, currentKey);
                            if (owner != null) {
                                owner.checkStorage(self);
                            }
                            if (equal) {
                                return string(inliningTarget, self, (TruffleString) currentKey, -1, owner, readKey, noValueProfile);
                            }
                        }
                    }
                }
                return null;
            }

            @TruffleBoundary
            private static Iterator<Object> getKeysIterator(Shape shape) {
                return shape.getKeys().iterator();
            }

            @TruffleBoundary
            private static Object getNext(Iterator<Object> keys) {
                return keys.next();
            }

            @TruffleBoundary
            private static boolean hasNext(Iterator<Object> keys) {
                return keys.hasNext();
            }
        }
    }

    void setStringKey(Node inliningTarget, TruffleString key, Object value, DynamicObject.PutNode putNode,
                    InlinedBranchProfile invalidateLengthProfile, DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
        invalidateLength(inliningTarget, value, invalidateLengthProfile, setShapeFlagsNode);
        putNode.execute(store, key, assertNoJavaString(value));
    }

    private void invalidateLength(Node inliningTarget, InlinedBranchProfile invalidateLengthProfile) {
        if (cachedLength >= 0) {
            invalidateLengthProfile.enter(inliningTarget);
            cachedLength = -1;
        }
    }

    private void invalidateLength(Node inliningTarget, Object value, InlinedBranchProfile invalidateLengthProfile, DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
        invalidateLength(inliningTarget, invalidateLengthProfile);
        // Dictionary writes bypass WriteAttributeToObjectNode's maintenance of this flag.
        if (value == PNone.NO_VALUE && store instanceof PythonManagedClass) {
            setShapeFlagsNode.executeAdd(store, PythonObject.HAS_NO_VALUE_PROPERTIES);
        }
    }

    boolean shouldTransitionOnPut() {
        // For now, we do not use SIZE_THRESHOLD condition to transition storages that wrap
        // dictionaries retrieved via object's __dict__
        boolean notDunderDict = store instanceof Store;
        int propertyCount = store.getShape().getPropertyCount();
        return notDunderDict && propertyCount > SIZE_THRESHOLD;
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class UpdateStringSubclassKey extends Node {
        abstract boolean execute(Node inliningTarget, DynamicObjectStorage self, Object key, Object value);

        @Specialization
        static boolean doIt(Node inliningTarget, DynamicObjectStorage self, Object key, Object value,
                        @Cached NormalizeStringKeyNode normalizeStringKeyNode,
                        @Cached DynamicObject.GetNode getNode,
                        @Cached DynamicObject.PutNode putNode,
                        @Cached InlinedBranchProfile invalidateLengthProfile,
                        @Cached DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
            if (!(key instanceof PString || key instanceof PythonAbstractNativeObject)) {
                return false;
            }
            Object match = normalizeStringKeyNode.execute(inliningTarget, key);
            // Only replace an existing exact string key. A new key must retain its identity.
            if (match instanceof TruffleString string && !self.shouldTransitionOnPut() && getNode.execute(self.store, string, PNone.NO_VALUE) != PNone.NO_VALUE) {
                if (value == PNone.NO_VALUE) {
                    self.setStringKey(inliningTarget, string, value, putNode, invalidateLengthProfile, setShapeFlagsNode);
                } else {
                    // Replacing a live value preserves the cached length.
                    putNode.execute(self.store, string, assertNoJavaString(value));
                }
                return true;
            }
            return false;
        }
    }

    @ImportStatic(PGuards.class)
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class ClearNode extends Node {
        public abstract HashingStorage execute(Node node, HashingStorage receiver);

        @Specialization(guards = "!isPythonObject(receiver.getStore())")
        static HashingStorage clearPlain(@SuppressWarnings("unused") DynamicObjectStorage receiver) {
            // Active iterators need the old store to translate their cursor after a clear, so keep it a it is
            return EmptyStorage.INSTANCE;
        }

        @Specialization(guards = "isPythonObject(receiver.getStore())")
        static HashingStorage clearObjectBacked(Node inliningTarget, DynamicObjectStorage receiver,
                        @Cached HiddenAttr.ReadNode readHiddenAttrNode,
                        @Cached DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
            /*
             * We cannot use resetShape as that would lose hidden keys, such as CLASS or OBJ_ID.
             * Construct a new storage instead and set it as the object's __dict__'s storage.
             */
            DynamicObjectStorage newStorage = new DynamicObjectStorage(new Store(PythonLanguage.get(inliningTarget).getEmptyShape()));
            PythonObject owner = (PythonObject) receiver.getStore();
            PDict dict = (PDict) readHiddenAttrNode.execute(inliningTarget, owner, HiddenAttr.DICT, null);
            if (dict != null && dict.getDictStorage() == receiver) {
                setShapeFlagsNode.executeAdd(owner, PythonObject.HAS_DICT | PythonObject.HAS_MATERIALIZED_DICT);
                dict.setDictStorage(newStorage);
            }
            return newStorage;
        }
    }

    @ImportStatic({PGuards.class, DynamicObjectStorage.class})
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class Copy extends Node {
        abstract DynamicObjectStorage execute(Node node, DynamicObjectStorage receiver);

        @Specialization
        public static DynamicObjectStorage copy(DynamicObjectStorage receiver,
                        @Bind Node inliningTarget,
                        @Cached DynamicObject.CopyPropertiesNode copyPropertiesNode) {
            DynamicObject copy = new Store(PythonLanguage.get(inliningTarget).getEmptyShape());
            copyPropertiesNode.execute(receiver.store, copy);
            return new DynamicObjectStorage(copy);
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class DynamicObjectStorageSetStringKey extends SpecializedSetStringKey {
        @Specialization
        static HashingStorage doIt(Node inliningTarget, HashingStorage self, TruffleString key, Object value,
                        @Cached DynamicObject.PutNode putNode,
                        @Cached InlinedBranchProfile invalidateLengthProfile,
                        @Cached DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
            ((DynamicObjectStorage) self).setStringKey(inliningTarget, key, value, putNode, invalidateLengthProfile, setShapeFlagsNode);
            return self;
        }
    }
}
