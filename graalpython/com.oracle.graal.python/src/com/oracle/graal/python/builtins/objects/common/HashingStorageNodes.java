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
package com.oracle.graal.python.builtins.objects.common;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.TypeError;
import static com.oracle.graal.python.nodes.ErrorMessages.FOREIGN_OBJ_ISNT_REVERSE_ITERABLE;

import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.common.DynamicObjectStorage.NormalizeStringKeyNode;
import com.oracle.graal.python.builtins.objects.common.DynamicObjectStorage.UpdateStringSubclassKey;
import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage.EconomicMapSetStringKey;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.DelItemNode;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageAddAllToCollectionNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageAddAllToOtherNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageCopyNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageForEachNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageGetIteratorNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageGetReverseIteratorNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageIteratorKeyHashNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageIteratorKeyNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageIteratorNextNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageIteratorValueNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageLenNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodesFactory.HashingStorageSetItemNodeGen;
import com.oracle.graal.python.builtins.objects.common.KeywordsStorage.GetKeywordsStorageItemNode;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap.PutNode;
import com.oracle.graal.python.builtins.objects.common.PHashingCollection.StorageChangedException;
import com.oracle.graal.python.builtins.objects.function.PKeyword;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.lib.PyObjectRichCompareBool;
import com.oracle.graal.python.lib.PyUnicodeCheckExactNode;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.interop.PForeignToPTypeNode;
import com.oracle.graal.python.nodes.util.CastBuiltinStringToTruffleStringNode;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.CompilerDirectives.ValueType;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.TruffleSafepoint;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.InvalidArrayIndexException;
import com.oracle.truffle.api.interop.StopIterationException;
import com.oracle.truffle.api.interop.UnsupportedMessageException;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.DynamicObject;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.profiles.InlinedLoopConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

public class HashingStorageNodes {

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageGetItemWithHash extends Node {

        public abstract Object execute(Frame frame, Node inliningTarget, HashingStorage self, Object key, long keyHash, PHashingCollection owner) throws StorageChangedException;

        @Specialization
        static Object economicMap(Frame frame, Node inliningTarget, EconomicMapStorage self, Object key, long keyHash, PHashingCollection owner,
                        @Cached ObjectHashMap.GetNode getNode) throws StorageChangedException {
            return getNode.executeChecked(frame, inliningTarget, self, key, keyHash, owner);
        }

        @Specialization
        // Most callers have a fast-path for DynamicObjectStorage and string keys or they deal mostly with economic maps, so this should be fairly uncommon
        @InliningCutoff
        static Object dom(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, long keyHash, PHashingCollection owner,
                        @Cached DynamicObjectStorage.GetItemNode getNode) throws StorageChangedException {
            return getNode.execute(frame, inliningTarget, self, key, keyHash, owner);
        }

        @Specialization
        @SuppressWarnings("unused")
        static Object empty(Frame frame, EmptyStorage self, Object key, long keyHash, PHashingCollection owner) {
            return null;
        }

        @Specialization
        @InliningCutoff
        static Object keywords(Frame frame, Node inliningTarget, KeywordsStorage self, Object key, long keyHash, PHashingCollection owner,
                        @Cached GetKeywordsStorageItemNode getNode) throws StorageChangedException {
            return getNode.execute(frame, inliningTarget, self, key, keyHash, owner);
        }

        @Specialization
        static Object foreign(Node inliningTarget, ForeignHashingStorage self, Object key, long keyHash, @SuppressWarnings("unused") PHashingCollection owner,
                        @Cached ForeignHashingStorage.GetNode getNode) {
            return getNode.execute(inliningTarget, self, key);
        }
    }

    abstract static class SpecializedSetStringKey extends Node {
        public abstract HashingStorage execute(Node inliningTarget, HashingStorage self, TruffleString key, Object value);
    }

    static EconomicMapStorage dynamicObjectStorageToEconomicMap(Node inliningTarget, DynamicObjectStorage s,
                    DynamicObject.SetShapeFlagsNode setShapeFlags,
                    DynamicObject.GetKeyArrayNode getKeyArrayNode, DynamicObject.GetNode getNode,
                    PyObjectHashNode hashNode, ObjectHashMap.PutNode putNode) {
        DynamicObject store = s.store;
        if (store instanceof PythonObject pyObj) {
            setShapeFlags.executeAdd(pyObj, PythonObject.HAS_MATERIALIZED_DICT);
        }
        Object[] keys = getKeyArrayNode.execute(store);
        EconomicMapStorage result = EconomicMapStorage.create(keys.length);
        for (int i = 0; i < keys.length; i++) {
            Object k = keys[i];
            if (k instanceof TruffleString) {
                Object v = getNode.execute(store, k, PNone.NO_VALUE);
                if (v != PNone.NO_VALUE) {
                    result = (EconomicMapStorage) putNode.putAssumingStableStorage(null, inliningTarget, result, k, hashNode.execute(null, inliningTarget, k), v);
                }
            }
        }
        LoopNode.reportLoopCount(inliningTarget, keys.length);
        return result;
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    public abstract static class HashingStorageSetItemWithHash extends Node {

        /** Insertion into a storage being built or copied before it is installed in its owner. */
        final HashingStorage executeAssumingStableStorage(Frame frame, Node inliningTarget, HashingStorage self, Object key, long keyHash, Object value) {
            try {
                return execute(frame, inliningTarget, self, key, keyHash, value, null);
            } catch (StorageChangedException e) {
                // HashingStorageTransferItem passes a private result or a fixed foreign storage.
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }

        public abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage self, Object key, long keyHash, Object value, PHashingCollection owner)
                        throws StorageChangedException;

        @Specialization
        static HashingStorage economicMap(Frame frame, Node inliningTarget, EconomicMapStorage self, Object key, long keyHash, Object value, PHashingCollection owner,
                        @Exclusive @Cached PutNode putNode) throws StorageChangedException {
            return putNode.executeChecked(frame, inliningTarget, self, key, keyHash, value, owner, self);
        }

        @Specialization
        static HashingStorage empty(Frame frame, Node inliningTarget, @SuppressWarnings("unused") EmptyStorage self, Object key, long keyHash, Object value,
                        @SuppressWarnings("unused") PHashingCollection owner,
                        @Exclusive @Cached PutNode putNode) {
            EconomicMapStorage result = EconomicMapStorage.create(1);
            return putNode.executeAssumingStableStorage(frame, inliningTarget, result, key, keyHash, value);
        }

        @Specialization(guards = "!self.shouldTransitionOnPut()")
        static HashingStorage domStringKey(Node inliningTarget, DynamicObjectStorage self, TruffleString key, long keyHash, Object value, @SuppressWarnings("unused") PHashingCollection owner,
                        @Cached DynamicObject.PutNode putNode,
                        @Cached InlinedBranchProfile invalidateLengthProfile,
                        @Cached DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
            self.setStringKey(inliningTarget, key, value, putNode, invalidateLengthProfile, setShapeFlagsNode);
            return self;
        }

        @Specialization(replaces = "domStringKey")
        @InliningCutoff
        static HashingStorage dom(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, long keyHash, Object value, PHashingCollection owner,
                        @Cached InlinedConditionProfile shouldTransitionProfile,
                        @Exclusive @Cached PyUnicodeCheckExactNode isBuiltinString,
                        @Cached DOMStorageSetItemWithHash domNode) throws StorageChangedException {
            boolean transition = true;
            if (shouldTransitionProfile.profile(inliningTarget, !self.shouldTransitionOnPut())) {
                if (isBuiltinString.execute(inliningTarget, key)) {
                    transition = false;
                }
            }
            return domNode.execute(frame, inliningTarget, self, key, keyHash, value, transition, owner);
        }

        @Specialization
        @InliningCutoff
        static HashingStorage keywords(Frame frame, Node inliningTarget, KeywordsStorage self, Object key, long keyHash, Object value, PHashingCollection owner,
                        @Exclusive @Cached PutNode putNode,
                        @Cached EconomicMapSetStringKey specializedPutNode) throws StorageChangedException {
            // TODO: do we want to try DynamicObjectStorage if the key is a string?
            EconomicMapStorage result = EconomicMapStorage.create(self.length());
            result = (EconomicMapStorage) self.addAllTo(inliningTarget, result, specializedPutNode);
            return putNode.executeChecked(frame, inliningTarget, result, key, keyHash, value, owner, self);
        }

        @Specialization
        static HashingStorage foreign(Node inliningTarget, ForeignHashingStorage self, Object key, long keyHash, Object value, @SuppressWarnings("unused") PHashingCollection owner,
                        @Cached ForeignHashingStorage.PutNode putNode) {
            putNode.execute(inliningTarget, self, key, value);
            return self;
        }

        @GenerateUncached
        @GenerateInline
        @GenerateCached(false)
        @ImportStatic(PGuards.class)
        abstract static class DOMStorageSetItemWithHash extends Node {
            public abstract HashingStorage execute(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, long keyHash, Object value,
                            boolean transition, PHashingCollection owner) throws StorageChangedException;

            @Specialization(guards = {"!transition", "isBuiltinString.execute(inliningTarget, key)"}, limit = "1")
            static HashingStorage domStringKey(Node inliningTarget, DynamicObjectStorage self, Object key, long keyHash, Object value, boolean transition,
                            @SuppressWarnings("unused") PHashingCollection owner,
                            @SuppressWarnings("unused") @Cached PyUnicodeCheckExactNode isBuiltinString,
                            @Cached CastBuiltinStringToTruffleStringNode castStr,
                            @Cached DynamicObject.PutNode putNode,
                            @Cached InlinedBranchProfile invalidateLengthProfile,
                            @Shared("setShapeFlags") @Cached DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
                self.setStringKey(inliningTarget, castStr.execute(inliningTarget, key), value, putNode, invalidateLengthProfile, setShapeFlagsNode);
                return self;
            }

            @Fallback
            static HashingStorage domTransition(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, long keyHash, Object value, boolean transition, PHashingCollection owner,
                            @Cached UpdateStringSubclassKey updateStringSubclassKey,
                            @Cached PyObjectHashNode hashNode,
                            @Cached ObjectHashMap.PutNode putUnsafeNode,
                            @Cached PutNode putNode,
                            @Shared("setShapeFlags") @Cached DynamicObject.SetShapeFlagsNode setShapeFlags,
                            @Cached DynamicObject.GetKeyArrayNode getKeyArrayNode,
                            @Cached DynamicObject.GetNode getNode) throws StorageChangedException {
                if (updateStringSubclassKey.execute(inliningTarget, self, key, value)) {
                    return self;
                }
                EconomicMapStorage result = dynamicObjectStorageToEconomicMap(inliningTarget, self, setShapeFlags, getKeyArrayNode, getNode, hashNode, putUnsafeNode);
                if (owner == null) {
                    return putNode.executeAssumingStableStorage(frame, inliningTarget, result, key, keyHash, value);
                }
                // Compare against the same entries that a reentrant update will modify.
                owner.setDictStorage(result);
                return putNode.executeChecked(frame, inliningTarget, result, key, keyHash, value, owner, result);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageSetDefault extends Node {
        /**
         * Returns the existing value, or inserts the default and returns {@code null}.
         */
        public abstract Object execute(Frame frame, Node inliningTarget, HashingStorage storage, Object key, long hash, Object value, PHashingCollection owner)
                        throws StorageChangedException;

        @Specialization
        static Object economicMap(Frame frame, Node inliningTarget, EconomicMapStorage storage, Object key, long hash, Object value, PHashingCollection owner,
                        @Exclusive @Cached PutNode putNode) throws StorageChangedException {
            return putNode.putIfAbsent(frame, inliningTarget, storage, key, hash, value, owner);
        }

        @Specialization
        static Object empty(Frame frame, Node inliningTarget, @SuppressWarnings("unused") EmptyStorage storage, Object key, long hash, Object value, PHashingCollection owner,
                        @Exclusive @Cached PutNode putNode) {
            owner.setDictStorage((EconomicMapStorage) putNode.executeAssumingStableStorage(frame, inliningTarget, EconomicMapStorage.create(1), key, hash, value));
            return null;
        }

        @Specialization
        @InliningCutoff
        static Object keywords(Frame frame, Node inliningTarget, KeywordsStorage storage, Object key, long hash, Object value, PHashingCollection owner,
                        @Cached GetKeywordsStorageItemNode getItem,
                        @Cached EconomicMapSetStringKey addKeyword,
                        @Exclusive @Cached InlinedBranchProfile missing) throws StorageChangedException {
            Object existing = getItem.execute(frame, inliningTarget, storage, key, hash, owner);
            if (existing == null) {
                missing.enter(inliningTarget);
                EconomicMapStorage map = EconomicMapStorage.create(storage.length());
                map = (EconomicMapStorage) storage.addAllTo(inliningTarget, map, addKeyword);
                owner.setDictStorage(map.putKnownAbsent(key, hash, value));
            }
            return existing;
        }

        @Specialization
        @InliningCutoff
        static Object dynamic(Frame frame, Node inliningTarget, DynamicObjectStorage storage, Object key, long hash, Object value, PHashingCollection owner,
                        @Cached NormalizeStringKeyNode normalizeKey,
                        @Cached PyUnicodeCheckExactNode isExactString,
                        @Cached PyObjectHashNode hashNode,
                        @Cached DynamicObject.GetNode getNode,
                        @Cached DynamicObject.PutNode setNode,
                        @Cached DynamicObject.SetShapeFlagsNode setShapeFlags,
                        @Cached DynamicObject.GetKeyArrayNode getKeyArrayNode,
                        @Exclusive @Cached InlinedBranchProfile invalidateLength,
                        @Exclusive @Cached InlinedBranchProfile transition,
                        @Exclusive @Cached PutNode putNode) throws StorageChangedException {
            Object normalized = key instanceof TruffleString ? key : normalizeKey.execute(inliningTarget, key);
            if (normalized instanceof TruffleString string && (key == string || hash == hashNode.execute(frame, inliningTarget, string))) {
                Object existing = getNode.execute(storage.store, string, PNone.NO_VALUE);
                if (existing != PNone.NO_VALUE) {
                    return existing;
                }
                if (!storage.shouldTransitionOnPut() && isExactString.execute(inliningTarget, key)) {
                    storage.setStringKey(inliningTarget, string, value, setNode, invalidateLength, setShapeFlags);
                    return null;
                }
            }

            transition.enter(inliningTarget);
            EconomicMapStorage map = dynamicObjectStorageToEconomicMap(inliningTarget, storage, setShapeFlags, getKeyArrayNode, getNode, hashNode, putNode);
            if (normalized == null) {
                // Equality can mutate the dictionary. Publish the map so callbacks operate on the
                // same storage we probe.
                owner.setDictStorage(map);
                return putNode.putIfAbsent(frame, inliningTarget, map, key, hash, value, owner);
            }
            owner.setDictStorage((EconomicMapStorage) map.putKnownAbsent(key, hash, value));
            return null;
        }
    }

    /**
     * This unfortunately duplicates most of the logic in {@link HashingStorageSetItemWithHash}, but
     * here we want to avoid computing the hash if we happen to be setting an item into a storage
     * that does not need the Python hash at all.
     */
    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    @ImportStatic(PGuards.class)
    public abstract static class HashingStorageSetItem extends Node {

        @NeverDefault
        public static HashingStorageSetItem create() {
            return HashingStorageSetItemNodeGen.create();
        }

        public static HashingStorage executeUncached(HashingStorage storage, Object key, Object value) {
            return HashingStorageSetItemNodeGen.getUncached().execute(null, null, storage, key, value);
        }

        public final HashingStorage executeCached(Frame frame, HashingStorage storage, Object key, Object value) {
            return execute(frame, this, storage, key, value);
        }

        public final HashingStorage execute(Node inliningTarget, HashingStorage self, TruffleString key, Object value) {
            // Shortcut for frequent usage with TruffleString. We do not need a frame in such case,
            // because the string's __hash__ does not need it. Some fast-paths avoid even invoking
            // __hash__ for string keys
            return execute(null, inliningTarget, self, key, value);
        }

        public abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage self, Object key, Object value);

        @Specialization
        static HashingStorage economicMap(Frame frame, Node inliningTarget, EconomicMapStorage self, Object key, Object value,
                        @Exclusive @Cached PyObjectHashNode hashNode,
                        @Exclusive @Cached PutNode putNode) {
            return putNode.executeAssumingStableStorage(frame, inliningTarget, self, key, hashNode.execute(frame, inliningTarget, key), value);
        }

        @Specialization
        static HashingStorage empty(Frame frame, Node inliningTarget, @SuppressWarnings("unused") EmptyStorage self, Object key, Object value,
                        @Exclusive @Cached PyObjectHashNode hashNode,
                        @Exclusive @Cached PutNode putNode) {
            // Route the first insertion through the EconomicMapStorage specialization so the
            // EmptyStorage fast path keeps sharing the regular EconomicMapStorage setup logic.
            // The ObjectHashMap.PutNode is @Exclusive because profiles for a put into a freshly
            // allocated map can differ from puts into a map that already has or will soon have
            // more entries.
            // TODO: do we want to try DynamicObjectStorage if the key is a string?
            return economicMap(frame, inliningTarget, EconomicMapStorage.create(1), key, value, hashNode, putNode);
        }

        @Specialization(guards = "!self.shouldTransitionOnPut()")
        static HashingStorage domStringKey(Node inliningTarget, DynamicObjectStorage self, TruffleString key, Object value,
                        @Cached DynamicObject.PutNode putNode,
                        @Cached InlinedBranchProfile invalidateLengthProfile,
                        @Cached DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
            self.setStringKey(inliningTarget, key, value, putNode, invalidateLengthProfile, setShapeFlagsNode);
            return self;
        }

        @Specialization(replaces = "domStringKey")
        @InliningCutoff
        static HashingStorage dom(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, Object value,
                        @Cached InlinedConditionProfile shouldTransitionProfile,
                        @Exclusive @Cached PyUnicodeCheckExactNode isBuiltinString,
                        @Cached DOMStorageSetItem domNode) {
            boolean transition = true;
            if (shouldTransitionProfile.profile(inliningTarget, !self.shouldTransitionOnPut())) {
                if (isBuiltinString.execute(inliningTarget, key)) {
                    transition = false;
                }
            }
            return domNode.execute(frame, inliningTarget, self, key, value, transition);
        }

        @Specialization
        @InliningCutoff
        static HashingStorage keywords(Frame frame, Node inliningTarget, KeywordsStorage self, Object key, Object value,
                        @Exclusive @Cached PyObjectHashNode hashNode,
                        @Exclusive @Cached PutNode putNode,
                        @Cached EconomicMapSetStringKey specializedPutNode) {
            // TODO: do we want to try DynamicObjectStorage if the key is a string?
            EconomicMapStorage result = EconomicMapStorage.create(self.length());
            result = (EconomicMapStorage) self.addAllTo(inliningTarget, result, specializedPutNode);
            return economicMap(frame, inliningTarget, result, key, value, hashNode, putNode);
        }

        @Specialization
        static HashingStorage foreign(Node inliningTarget, ForeignHashingStorage self, Object key, Object value,
                        @Cached ForeignHashingStorage.PutNode putNode) {
            putNode.execute(inliningTarget, self, key, value);
            return self;
        }

        public static HashingStorageSetItem getUncached() {
            return HashingStorageSetItemNodeGen.getUncached();
        }

        @GenerateUncached
        @GenerateInline
        @GenerateCached(false)
        @ImportStatic(PGuards.class)
        abstract static class DOMStorageSetItem extends Node {
            public abstract HashingStorage execute(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, Object value,
                            boolean transition);

            @Specialization(guards = {"!transition", "isBuiltinString.execute(inliningTarget, key)"}, limit = "1")
            static HashingStorage domStringKey(Node inliningTarget, DynamicObjectStorage self, Object key, Object value, boolean transition,
                            @SuppressWarnings("unused") @Cached PyUnicodeCheckExactNode isBuiltinString,
                            @Cached DynamicObject.PutNode putNode,
                            @Cached CastBuiltinStringToTruffleStringNode castStr,
                            @Cached InlinedBranchProfile invalidateLengthProfile,
                            @Shared("setShapeFlags") @Cached DynamicObject.SetShapeFlagsNode setShapeFlagsNode) {
                self.setStringKey(inliningTarget, castStr.execute(inliningTarget, key), value, putNode, invalidateLengthProfile, setShapeFlagsNode);
                return self;
            }

            @Fallback
            static HashingStorage domTransition(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object key, Object value, boolean transition,
                            @Cached UpdateStringSubclassKey updateStringSubclassKey,
                            @Cached PyObjectHashNode hashNode,
                            @Cached ObjectHashMap.PutNode putUnsafeNode,
                            @Cached PutNode putNode,
                            @Shared("setShapeFlags") @Cached DynamicObject.SetShapeFlagsNode setShapeFlags,
                            @Cached DynamicObject.GetKeyArrayNode getKeyArrayNode,
                            @Cached DynamicObject.GetNode getNode) {
                if (updateStringSubclassKey.execute(inliningTarget, self, key, value)) {
                    return self;
                }
                EconomicMapStorage result = dynamicObjectStorageToEconomicMap(inliningTarget, self, setShapeFlags, getKeyArrayNode, getNode, hashNode, putUnsafeNode);
                return putNode.executeAssumingStableStorage(frame, inliningTarget, result, key, hashNode.execute(frame, inliningTarget, key), value);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    abstract static class RemoveItemNode extends Node {
        /*
         * When needsValue is true, this node either returns the value which was associated with key
         * if found, and null otherwise. When needsValue is false, it returns true if it found and
         * removed the key and false otherwise.
         */
        abstract Object execute(Frame frame, Node inliningTarget, HashingStorage self, Object key, long hash, boolean needsValue, PHashingCollection toUpdate) throws StorageChangedException;

        @Specialization(guards = "isEconomicMapOrEmpty(self)")
        static Object economicMap(Frame frame, Node inliningTarget, HashingStorage self, Object key, long hash, boolean needsValue, PHashingCollection toUpdate,
                        @Exclusive @Cached InlinedBranchProfile isEconomicMapProfile,
                        @Exclusive @Cached ObjectHashMap.RemoveNode removeNode) throws StorageChangedException {
            if (self instanceof EconomicMapStorage economicMap) {
                isEconomicMapProfile.enter(inliningTarget);
                Object result = removeNode.executeChecked(frame, inliningTarget, economicMap, key, hash, toUpdate);
                return needsValue ? result : result != null;
            }
            return needsValue ? null : false;
        }

        @Specialization
        @InliningCutoff
        static Object domStringKey(Frame frame, Node inliningTarget, DynamicObjectStorage self, Object keyObj, long hash, boolean needsValue, PHashingCollection toUpdate,
                        @Cached DynamicObjectStorage.NormalizeStringKeyNode normalizeStringKeyNode,
                        @Exclusive @Cached PyObjectHashNode hashNode,
                        @Cached PyObjectRichCompareBool eqNode,
                        @Cached DynamicObject.GetKeyArrayNode getKeyArrayNode,
                        @Cached DynamicObject.GetNode getNode,
                        @Cached DynamicObject.PutNode putNode,
                        @Exclusive @Cached InlinedBranchProfile invalidateLengthProfile,
                        @Cached DynamicObject.SetShapeFlagsNode setShapeFlagsNode) throws StorageChangedException {
            Object match = keyObj instanceof TruffleString ? keyObj : normalizeStringKeyNode.execute(inliningTarget, keyObj);
            if (match == PNone.NO_VALUE) {
                return needsValue ? null : false;
            }
            TruffleString key;
            if (match instanceof TruffleString string) {
                key = string;
            } else {
                DynamicObject store = self.store;
                key = null;
                for (Object currentKey : getKeyArrayNode.execute(store)) {
                    if (currentKey instanceof TruffleString currentString && hashNode.execute(frame, inliningTarget, currentString) == hash &&
                                    getNode.execute(store, currentString, PNone.NO_VALUE) != PNone.NO_VALUE) {
                        boolean equal = eqNode.executeEq(frame, inliningTarget, keyObj, currentString);
                        toUpdate.checkStorage(self);
                        if (equal) {
                            key = currentString;
                            break;
                        }
                    }
                }
                if (key == null) {
                    return needsValue ? null : false;
                }
            }
            Object value = getNode.execute(self.store, key, PNone.NO_VALUE);
            if (value == PNone.NO_VALUE) {
                return needsValue ? null : false;
            }
            self.setStringKey(inliningTarget, key, PNone.NO_VALUE, putNode, invalidateLengthProfile, setShapeFlagsNode);
            return needsValue ? value : true;
        }

        @Specialization
        @InliningCutoff
        static Object keywords(Frame frame, Node inliningTarget, KeywordsStorage self, Object key, long hash, boolean needsValue, PHashingCollection toUpdate,
                        @Exclusive @Cached ObjectHashMap.RemoveNode removeNode,
                        @Cached EconomicMapSetStringKey specializedPutNode) throws StorageChangedException {
            EconomicMapStorage newStorage = EconomicMapStorage.create(self.length());
            newStorage = (EconomicMapStorage) self.addAllTo(inliningTarget, newStorage, specializedPutNode);
            toUpdate.setDictStorage(newStorage);
            Object result = removeNode.executeChecked(frame, inliningTarget, newStorage, key, hash, toUpdate);
            return needsValue ? result : result != null;
        }
    }

    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    public abstract static class HashingStorageLen extends Node {
        public static int executeUncached(HashingStorage dictStorage) {
            return HashingStorageLenNodeGen.getUncached().execute(null, dictStorage);
        }

        public final int executeCached(HashingStorage storage) {
            return execute(this, storage);
        }

        @NeverDefault
        public static HashingStorageLen create() {
            return HashingStorageLenNodeGen.create();
        }

        public abstract int execute(Node inliningTarget, HashingStorage storage);

        @Specialization
        static int economicMap(EconomicMapStorage self) {
            return self.length();
        }

        @Specialization
        @InliningCutoff
        static int dom(DynamicObjectStorage self,
                        @Cached(inline = false) DynamicObjectStorage.LengthNode lengthNode) {
            return lengthNode.execute(self);
        }

        @Specialization
        @SuppressWarnings("unused")
        static int empty(EmptyStorage self) {
            return 0;
        }

        @Specialization
        static int keywords(KeywordsStorage self) {
            return self.length();
        }

        @Specialization
        static int foreign(Node inliningTarget, ForeignHashingStorage self,
                        @Cached ForeignHashingStorage.LengthNode lengthNode) {
            return lengthNode.execute(inliningTarget, self);
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageClear extends Node {
        public abstract HashingStorage execute(Node inliningTarget, HashingStorage storage);

        @Specialization
        static HashingStorage economicMap(EconomicMapStorage self) {
            return self.clear();
        }

        @Specialization
        @InliningCutoff
        static HashingStorage dom(Node inliningTarget, DynamicObjectStorage self,
                        @Cached DynamicObjectStorage.ClearNode clearNode) {
            return clearNode.execute(inliningTarget, self);
        }

        @Specialization
        static HashingStorage foreign(Node inliningTarget, ForeignHashingStorage self,
                        @Cached ForeignHashingStorage.ClearNode clearNode) {
            clearNode.execute(inliningTarget, self);
            return self;
        }

        @Fallback
        static HashingStorage empty(@SuppressWarnings("unused") HashingStorage self) {
            return EmptyStorage.INSTANCE;
        }
    }

    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    public abstract static class HashingStorageCopy extends Node {

        @NeverDefault
        public static HashingStorageCopy create() {
            return HashingStorageCopyNodeGen.create();
        }

        public static HashingStorage executeUncached(HashingStorage source) {
            return HashingStorageCopyNodeGen.getUncached().execute(null, source);
        }

        public final HashingStorage executeCached(HashingStorage source) {
            return execute(this, source);
        }

        public abstract HashingStorage execute(Node inliningTarget, HashingStorage source);

        @Specialization
        static HashingStorage economic(EconomicMapStorage map) {
            return map.copy();
        }

        @Specialization
        static EmptyStorage empty(@SuppressWarnings("unused") EmptyStorage map) {
            return EmptyStorage.INSTANCE;
        }

        @Specialization
        @InliningCutoff
        static DynamicObjectStorage dom(Node inliningTarget, DynamicObjectStorage dom,
                        @Cached DynamicObjectStorage.Copy copyNode) {
            return copyNode.execute(inliningTarget, dom);
        }

        @Specialization
        static HashingStorage keywords(KeywordsStorage self) {
            return self.copy();
        }

        @Specialization
        static HashingStorage foreign(Node inliningTarget, ForeignHashingStorage self,
                        @Cached HashingStorageAddAllToOther addAllToOther) {
            // We don't know if __eq__ on the keys has side effects and might mutate this dict so
            // assume yes
            var copy = EconomicMapStorage.createWithSideEffects();
            return addAllToOther.executeWithFixedStorage(null, inliningTarget, self, copy);
        }
    }

    @ValueType
    public static final class HashingStorageIterator {
        int index = -1;
        Object currentValue;
        Object[] domKeys;
        final Object foreignHashEntriesIterator;
        final boolean isReverse;

        public HashingStorageIterator() {
            this(false);
        }

        public HashingStorageIterator(boolean isReverse) {
            this.domKeys = null;
            this.foreignHashEntriesIterator = null;
            this.isReverse = isReverse;
        }

        public HashingStorageIterator(Object[] domKeys, boolean isReverse) {
            this.domKeys = domKeys;
            this.foreignHashEntriesIterator = null;
            this.isReverse = isReverse;
        }

        public HashingStorageIterator(Object foreignHashEntriesIterator) {
            this.domKeys = null;
            this.foreignHashEntriesIterator = foreignHashEntriesIterator;
            this.isReverse = false;
        }

        /**
         * A dynamic-object cursor indexes the key array of a particular store, including hidden
         * and deleted properties. Translate through the live-entry position when switching stores.
         */
        public void checkStorageTransition(HashingStorage oldStorage, HashingStorage newStorage) {
            if (oldStorage instanceof DynamicObjectStorage || newStorage instanceof DynamicObjectStorage) {
                rebaseDynamicCursor(oldStorage, newStorage);
            }
        }

        @TruffleBoundary
        private void rebaseDynamicCursor(HashingStorage oldStorage, HashingStorage newStorage) {
            int before = Math.max(0, isReverse ? index : index + 1);
            if (oldStorage instanceof DynamicObjectStorage oldDom) {
                int live = 0;
                for (int i = 0; i < Math.min(before, domKeys.length); i++) {
                    if (isLiveProperty(oldDom, domKeys[i])) {
                        live++;
                    }
                }
                before = live;
            }

            if (newStorage instanceof DynamicObjectStorage newDom) {
                domKeys = DynamicObjectStorage.keyArray(newDom);
                int live = 0;
                for (int i = 0; i < domKeys.length; i++) {
                    if (isLiveProperty(newDom, domKeys[i]) && live++ == before) {
                        index = isReverse ? i : i - 1;
                        return;
                    }
                }
                index = isReverse ? domKeys.length : domKeys.length - 1;
            } else {
                domKeys = null;
                index = isReverse ? before : before - 1;
            }
        }

        private static boolean isLiveProperty(DynamicObjectStorage storage, Object key) {
            return key instanceof TruffleString && DynamicObject.GetNode.getUncached().execute(storage.store, key, PNone.NO_VALUE) != PNone.NO_VALUE;
        }

        private HashingStorageIterator(HashingStorageIterator original) {
            this.index = original.index;
            this.domKeys = original.domKeys;
            this.foreignHashEntriesIterator = null;
            this.isReverse = original.isReverse;
        }

        public HashingStorageIterator copy() {
            assert foreignHashEntriesIterator == null;
            return new HashingStorageIterator(this);
        }

        /** Returns the current entry position for C-API traversal. */
        public int getState() {
            return index;
        }

        public void setState(int state) {
            index = state;
        }
    }

    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    public abstract static class HashingStorageGetIterator extends PNodeWithContext {
        public static HashingStorageIterator executeUncached(HashingStorage storage) {
            return HashingStorageGetIteratorNodeGen.getUncached().execute(null, storage);
        }

        @NeverDefault
        public static HashingStorageGetIterator create() {
            return HashingStorageGetIteratorNodeGen.create();
        }

        public final HashingStorageIterator executeCached(HashingStorage storage) {
            return execute(this, storage);
        }

        public final HashingStorageIterator execute(Node node, HashingStorage storage) {
            HashingStorageIterator result = executeImpl(node, storage);
            assert !result.isReverse;
            return result;
        }

        public abstract HashingStorageIterator executeImpl(Node node, HashingStorage storage);

        @Specialization
        static HashingStorageIterator economicMap(@SuppressWarnings("unused") EconomicMapStorage self) {
            return new HashingStorageIterator();
        }

        @Specialization
        static HashingStorageIterator dom(DynamicObjectStorage self,
                        @Cached DynamicObject.GetKeyArrayNode getKeyArrayNode) {
            return new HashingStorageIterator(getKeyArrayNode.execute(self.store), false);
        }

        @Specialization
        static HashingStorageIterator empty(@SuppressWarnings("unused") EmptyStorage self) {
            return new HashingStorageIterator();
        }

        @Specialization
        static HashingStorageIterator keywords(@SuppressWarnings("unused") KeywordsStorage self) {
            return new HashingStorageIterator();
        }

        @Specialization
        static HashingStorageIterator foreign(ForeignHashingStorage self,
                        @CachedLibrary(limit = "getCallSiteInlineCacheMaxDepth()") InteropLibrary interop) {
            try {
                return new HashingStorageIterator(interop.getHashEntriesIterator(self.foreignDict));
            } catch (UnsupportedMessageException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageGetReverseIterator extends PNodeWithContext {
        public static HashingStorageIterator executeUncached(HashingStorage storage) {
            return HashingStorageGetReverseIteratorNodeGen.getUncached().execute(null, storage);
        }

        public final HashingStorageIterator execute(Node node, HashingStorage storage) {
            HashingStorageIterator result = executeImpl(node, storage);
            assert result.isReverse;
            return result;
        }

        abstract HashingStorageIterator executeImpl(Node node, HashingStorage storage);

        @Specialization
        static HashingStorageIterator economicMap(@SuppressWarnings("unused") EconomicMapStorage self) {
            HashingStorageIterator it = new HashingStorageIterator(true);
            it.index = self.entryEnd;
            return it;
        }

        @Specialization
        static HashingStorageIterator dom(DynamicObjectStorage self,
                        @Cached DynamicObject.GetKeyArrayNode getKeyArrayNode) {
            HashingStorageIterator it = new HashingStorageIterator(getKeyArrayNode.execute(self.store), true);
            it.index = it.domKeys.length;
            return it;
        }

        @Specialization
        static HashingStorageIterator empty(@SuppressWarnings("unused") EmptyStorage self) {
            return new HashingStorageIterator(true);
        }

        @Specialization
        static HashingStorageIterator keywords(@SuppressWarnings("unused") KeywordsStorage self) {
            HashingStorageIterator it = new HashingStorageIterator(true);
            it.index = self.length();
            return it;
        }

        @Specialization
        static HashingStorageIterator foreign(@SuppressWarnings("unused") ForeignHashingStorage self,
                        @Bind Node inliningTarget) {
            // InteropLibrary does not provide a reverse HashEntriesIterator
            throw PRaiseNode.raiseStatic(inliningTarget, TypeError, FOREIGN_OBJ_ISNT_REVERSE_ITERABLE);
        }
    }

    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    public abstract static class HashingStorageIteratorNext extends PNodeWithContext {
        public static boolean executeUncached(HashingStorage storage, HashingStorageIterator it) {
            return HashingStorageIteratorNextNodeGen.getUncached().execute(null, storage, it);
        }

        public final boolean executeCached(HashingStorage storage, HashingStorageIterator it) {
            return execute(this, storage, it);
        }

        @NeverDefault
        public static HashingStorageIteratorNext create() {
            return HashingStorageIteratorNextNodeGen.create();
        }

        /**
         * Returns {@code true} if the iterator has next value. Use nodes to get the current value,
         * key, and hash of the current key.
         */
        public abstract boolean execute(Node node, HashingStorage storage, HashingStorageIterator it);

        @Specialization(guards = "!it.isReverse")
        static boolean economicMap(EconomicMapStorage self, HashingStorageIterator it) {
            ObjectHashMap map = self;
            it.index++;
            while (it.index < map.entryEnd) {
                Object val = map.getValue(it.index);
                if (val != null) {
                    it.currentValue = val;
                    return true;
                }
                it.index++;
            }
            assert (it.currentValue = null) == null;
            return false;
        }

        @Specialization(guards = "it.isReverse")
        static boolean economicMapReverse(EconomicMapStorage self, HashingStorageIterator it) {
            ObjectHashMap map = self;
            it.index--;
            // A clear or compaction can leave the cursor past the end of the entries.
            if (Integer.compareUnsigned(it.index, map.entryEnd) < 0) {
                do {
                    Object val = map.getValue(it.index);
                    if (val != null) {
                        it.currentValue = val;
                        return true;
                    }
                } while (--it.index >= 0);
            }
            assert (it.currentValue = null) == null;
            return false;
        }

        @Specialization(guards = "!it.isReverse")
        static boolean dom(DynamicObjectStorage self, HashingStorageIterator it,
                        @Shared @Cached DynamicObject.GetNode getNode) {
            it.index++;
            while (it.index < it.domKeys.length) {
                if (it.domKeys[it.index] instanceof TruffleString) {
                    Object val = getNode.execute(self.store, it.domKeys[it.index], PNone.NO_VALUE);
                    if (val != PNone.NO_VALUE) {
                        it.currentValue = val;
                        return true;
                    }
                }
                it.index++;
            }
            assert (it.currentValue = null) == null;
            return false;
        }

        @Specialization(guards = "it.isReverse")
        static boolean domReverse(DynamicObjectStorage self, HashingStorageIterator it,
                        @Shared @Cached DynamicObject.GetNode getNode) {
            it.index--;
            while (it.index >= 0) {
                if (it.domKeys[it.index] instanceof TruffleString) {
                    Object val = getNode.execute(self.store, it.domKeys[it.index], PNone.NO_VALUE);
                    if (val != PNone.NO_VALUE) {
                        it.currentValue = val;
                        return true;
                    }
                }
                it.index--;
            }
            assert (it.currentValue = null) == null;
            return false;
        }

        @Specialization
        @SuppressWarnings("unused")
        static boolean empty(EmptyStorage self, HashingStorageIterator it) {
            return false;
        }

        @Specialization(guards = "!it.isReverse")
        static boolean keywords(KeywordsStorage self, HashingStorageIterator it) {
            return ++it.index < self.length();
        }

        @Specialization(guards = "it.isReverse")
        static boolean keywordsReverse(KeywordsStorage self, HashingStorageIterator it) {
            return --it.index >= 0 && it.index < self.length();
        }

        @Specialization(guards = "!it.isReverse")
        static boolean foreign(ForeignHashingStorage self, HashingStorageIterator it,
                        @CachedLibrary(limit = "getCallSiteInlineCacheMaxDepth()") InteropLibrary interop) {
            var iterator = it.foreignHashEntriesIterator;
            try {
                if (!interop.hasIteratorNextElement(iterator)) {
                    return false;
                }

                it.currentValue = interop.getIteratorNextElement(iterator);
                return true;
            } catch (UnsupportedMessageException | StopIterationException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }

        @Specialization(guards = "it.isReverse")
        static boolean foreignReverse(@SuppressWarnings("unused") ForeignHashingStorage self, HashingStorageIterator it,
                        @Bind Node inliningTarget) {
            // InteropLibrary does not provide a reverse HashEntriesIterator
            throw PRaiseNode.raiseStatic(inliningTarget, TypeError, FOREIGN_OBJ_ISNT_REVERSE_ITERABLE);
        }
    }

    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    public abstract static class HashingStorageIteratorValue extends PNodeWithContext {
        public static Object executeUncached(HashingStorage storage, HashingStorageIterator it) {
            return HashingStorageIteratorValueNodeGen.getUncached().execute(null, storage, it);
        }

        public final Object executeCached(HashingStorage storage, HashingStorageIterator it) {
            return execute(this, storage, it);
        }

        @NeverDefault
        public static HashingStorageIteratorValue create() {
            return HashingStorageIteratorValueNodeGen.create();
        }

        public abstract Object execute(Node node, HashingStorage storage, HashingStorageIterator it);

        @Specialization
        static Object economicMap(@SuppressWarnings("unused") EconomicMapStorage self, HashingStorageIterator it) {
            return it.currentValue;
        }

        @Specialization
        static Object dom(@SuppressWarnings("unused") DynamicObjectStorage self, HashingStorageIterator it) {
            return it.currentValue;
        }

        @Specialization
        @SuppressWarnings("unused")
        static boolean empty(EmptyStorage self, HashingStorageIterator it) {
            throw CompilerDirectives.shouldNotReachHere("empty in HashingStorageIteratorValue");
        }

        @Specialization
        static Object keywords(KeywordsStorage self, HashingStorageIterator it) {
            return self.keywords[it.index].getValue();
        }

        @InliningCutoff
        @Specialization
        static Object foreign(ForeignHashingStorage self, HashingStorageIterator it,
                        @CachedLibrary(limit = "getCallSiteInlineCacheMaxDepth()") InteropLibrary interop,
                        @Cached(inline = false) PForeignToPTypeNode toPythonNode) {
            try {
                var value = interop.readArrayElement(it.currentValue, 1);
                return toPythonNode.executeConvert(value);
            } catch (UnsupportedMessageException | InvalidArrayIndexException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }
    }

    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    public abstract static class HashingStorageIteratorKey extends PNodeWithContext {
        public static Object executeUncached(HashingStorage storage, HashingStorageIterator it) {
            return HashingStorageIteratorKeyNodeGen.getUncached().execute(null, storage, it);
        }

        public final Object executeCached(HashingStorage storage, HashingStorageIterator it) {
            return execute(this, storage, it);
        }

        @NeverDefault
        public static HashingStorageIteratorKey create() {
            return HashingStorageIteratorKeyNodeGen.create();
        }

        public abstract Object execute(Node node, HashingStorage storage, HashingStorageIterator it);

        @Specialization
        static Object economicMap(EconomicMapStorage self, HashingStorageIterator it) {
            return self.getKey(it.index);
        }

        @Specialization
        static TruffleString dom(@SuppressWarnings("unused") DynamicObjectStorage self, HashingStorageIterator it) {
            return (TruffleString) it.domKeys[it.index];
        }

        @Specialization
        @SuppressWarnings("unused")
        static boolean empty(EmptyStorage self, HashingStorageIterator it) {
            throw CompilerDirectives.shouldNotReachHere("empty in HashingStorageIteratorKey");
        }

        @Specialization
        static Object keywords(KeywordsStorage self, HashingStorageIterator it) {
            return self.keywords[it.index].getName();
        }

        @InliningCutoff
        @Specialization
        static Object foreign(ForeignHashingStorage self, HashingStorageIterator it,
                        @CachedLibrary(limit = "getCallSiteInlineCacheMaxDepth()") InteropLibrary interop,
                        @Cached(inline = false) PForeignToPTypeNode toPythonNode) {
            try {
                var key = interop.readArrayElement(it.currentValue, 0);
                return toPythonNode.executeConvert(key);
            } catch (UnsupportedMessageException | InvalidArrayIndexException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageIteratorKeyHash extends PNodeWithContext {
        public static long executeUncached(HashingStorage storage, HashingStorageIterator it) {
            return HashingStorageIteratorKeyHashNodeGen.getUncached().execute(null, null, storage, it);
        }

        public abstract long execute(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it);

        @Specialization
        static long economicMap(EconomicMapStorage self, HashingStorageIterator it) {
            return self.getHash(it.index);
        }

        @Specialization
        static long dom(@SuppressWarnings("unused") DynamicObjectStorage self, HashingStorageIterator it,
                        @Shared("hash") @Cached TruffleString.HashCodeNode hashNode) {
            return PyObjectHashNode.hash((TruffleString) it.domKeys[it.index], hashNode);
        }

        @Specialization
        @SuppressWarnings("unused")
        static long empty(EmptyStorage self, HashingStorageIterator it) {
            throw CompilerDirectives.shouldNotReachHere("empty in HashingStorageIteratorKey");
        }

        @Specialization
        static long keywords(KeywordsStorage self, HashingStorageIterator it,
                        @Shared("hash") @Cached TruffleString.HashCodeNode hashNode) {
            return PyObjectHashNode.hash(self.keywords[it.index].getName(), hashNode);
        }

        @InliningCutoff
        @Specialization
        static long foreign(Frame frame, Node inliningTarget, ForeignHashingStorage self, HashingStorageIterator it,
                        @CachedLibrary(limit = "getCallSiteInlineCacheMaxDepth()") InteropLibrary interop,
                        @Cached(inline = false) PForeignToPTypeNode toPythonNode,
                        @Cached PyObjectHashNode hashNode) {
            try {
                var key = interop.readArrayElement(it.currentValue, 0);
                key = toPythonNode.executeConvert(key);
                return hashNode.execute(frame, inliningTarget, key);
            } catch (UnsupportedMessageException | InvalidArrayIndexException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }
    }

    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStoragePop extends Node {
        /**
         * Returns {@code null} if there is nothing to pop, otherwise popped [key, value].
         */
        public abstract Object[] execute(Node inliningTarget, HashingStorage storage, Object toUpdate);

        @Specialization
        static Object[] economicMap(Node inliningTarget, EconomicMapStorage self, @SuppressWarnings("unused") Object toUpdate,
                        @Cached ObjectHashMap.PopNode popNode) {
            return popNode.execute(inliningTarget, self);
        }

        // Other storages should not have any side effects, it's OK if they call __eq__
        @Fallback
        static Object[] others(Node inliningTarget, HashingStorage storage, Object toUpdate,
                        @Cached DelItemNode delItem,
                        @Cached HashingStorageGetReverseIterator getReverseIterator,
                        @Cached HashingStorageIteratorNext iterNext,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorValue iterValue) {
            HashingStorageIterator it = getReverseIterator.execute(inliningTarget, storage);
            if (iterNext.execute(inliningTarget, storage, it)) {
                Object key = iterKey.execute(inliningTarget, storage, it);
                var result = new Object[]{key, iterValue.execute(inliningTarget, storage, it)};
                delItem.execute(null, inliningTarget, toUpdate, key);
                return result;
            }
            return null;
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageEq extends Node {
        public final boolean execute(Frame frame, Node inliningTarget, PHashingCollection a, PHashingCollection b) {
            return execute(frame, inliningTarget, a.getDictStorage(), a, b.getDictStorage(), b);
        }

        /** The owner is null for a foreign storage. */
        public abstract boolean execute(Frame frame, Node inliningTarget, HashingStorage aStorage, PHashingCollection aOwner,
                        HashingStorage bStorage, PHashingCollection bOwner);

        @Specialization
        static boolean doIt(Frame frame, Node inliningTarget, HashingStorage aStorage, PHashingCollection aOwner,
                        HashingStorage bStorage, PHashingCollection bOwner,
                        @Cached ForeignHashingStorage.GetNode getForeignBNode,
                        @Cached HashingCollectionNodes.GetItemWithHashNode getOwnedBNode,
                        @Cached HashingStorageLen lenANode,
                        @Cached HashingStorageLen lenBNode,
                        @Cached HashingStorageGetIterator getAIter,
                        @Cached HashingStorageIteratorNext aIterNext,
                        @Cached HashingStorageIteratorKey aIterKey,
                        @Cached HashingStorageIteratorValue aIterValue,
                        @Cached HashingStorageIteratorKeyHash aIterHash,
                        @Cached PyObjectRichCompareBool eqNode,
                        @Cached InlinedLoopConditionProfile loopProfile,
                        @Cached InlinedLoopConditionProfile earlyExitProfile,
                        @Cached InlinedConditionProfile aHasOwnerProfile,
                        @Cached InlinedConditionProfile bHasOwnerProfile,
                        @Cached InlinedBranchProfile storageChanged) {
            if (lenANode.execute(inliningTarget, aStorage) != lenBNode.execute(inliningTarget, bStorage)) {
                return false;
            }
            boolean aHasOwner = aHasOwnerProfile.profile(inliningTarget, aOwner != null);
            boolean bHasOwner = bHasOwnerProfile.profile(inliningTarget, bOwner != null);
            int loopCount = 0;
            try {
                HashingStorageIterator aIter = getAIter.execute(inliningTarget, aStorage);
                while (true) {
                    if (aHasOwner) {
                        HashingStorage current = aOwner.getDictStorage();
                        if (current != aStorage) {
                            storageChanged.enter(inliningTarget);
                            aIter.checkStorageTransition(aStorage, current);
                            aStorage = current;
                        }
                    }
                    if (!loopProfile.profile(inliningTarget, aIterNext.execute(inliningTarget, aStorage, aIter))) {
                        break;
                    }
                    if (CompilerDirectives.hasNextTier() && loopCount < Integer.MAX_VALUE) {
                        loopCount++;
                    }

                    Object aKey = aIterKey.execute(inliningTarget, aStorage, aIter);
                    long aHash = aIterHash.execute(frame, inliningTarget, aStorage, aIter);
                    Object aValue = aIterValue.execute(inliningTarget, aStorage, aIter);
                    Object bValue = bHasOwner ? getOwnedBNode.execute(frame, inliningTarget, bOwner, aKey, aHash) : getForeignBNode.execute(inliningTarget, (ForeignHashingStorage) bStorage, aKey);
                    if (earlyExitProfile.profile(inliningTarget, !(bValue == null || !eqNode.executeEq(frame, inliningTarget, bValue, aValue)))) {
                        // if->continue such that the "true" count of the profile represents the
                        // loop iterations and the "false" count the early exit
                        continue;
                    }
                    return false;
                }
            } finally {
                if (loopCount != 0) {
                    LoopNode.reportLoopCount(inliningTarget, loopCount);
                }
            }
            return true;
        }
    }

    private static final class AbortIteration extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private static final AbortIteration INSTANCE = new AbortIteration();

        public AbortIteration() {
            super(null, null);
        }

        @SuppressWarnings("sync-override")
        @Override
        public Throwable fillInStackTrace() {
            return this;
        }
    }

    public abstract static class HashingStorageForEachCallback<T> extends Node {
        public abstract T execute(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, T accumulator);
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageForEach extends Node {
        @SuppressWarnings("unchecked")
        public static <T> T executeUncachedWithFixedStorage(HashingStorage storage, HashingStorageForEachCallback<T> callback, T accumulator) {
            return (T) HashingStorageForEachNodeGen.getUncached().executeUntyped(null, null, storage, null, (HashingStorageForEachCallback<Object>) callback, accumulator);
        }

        /** Iterate the supplied storage even if a callback replaces its owner's storage. */
        public final <T> T executeWithFixedStorage(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageForEachCallback<T> callback, T accumulator) {
            return execute(frame, inliningTarget, storage, null, callback, accumulator);
        }

        /** Follow the owner when a callback replaces its storage. The caller defines mutation checks. */
        @SuppressWarnings("unchecked")
        public final <T> T execute(Frame frame, Node inliningTarget, HashingStorage storage, PHashingCollection owner, HashingStorageForEachCallback<T> callback, T accumulator) {
            CompilerAsserts.partialEvaluationConstant(callback);
            return (T) executeUntyped(frame, inliningTarget, storage, owner, (HashingStorageForEachCallback<Object>) callback, accumulator);
        }

        abstract Object executeUntyped(Frame frame, Node inliningTarget, HashingStorage storage, PHashingCollection owner, HashingStorageForEachCallback<Object> callback, Object accumulator);

        @Specialization
        static Object doIt(Frame frame, Node callbackInliningTarget, HashingStorage storage, PHashingCollection owner, HashingStorageForEachCallback<Object> callback, Object accumulatorIn,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageGetIterator getIter,
                        @Cached HashingStorageIteratorNext iterNext,
                        @Cached InlinedLoopConditionProfile loopProfile,
                        @Cached InlinedBranchProfile storageChanged) {
            int loopCount = 0;
            Object accumulator = accumulatorIn;
            try {
                HashingStorageIterator aIter = getIter.execute(inliningTarget, storage);
                while (loopProfile.profile(inliningTarget, iterNext.execute(inliningTarget, storage, aIter))) {
                    if (CompilerDirectives.hasNextTier() && loopCount < Integer.MAX_VALUE) {
                        loopCount++;
                    }
                    accumulator = callback.execute(frame, callbackInliningTarget, storage, aIter, accumulator);
                    if (owner != null) {
                        HashingStorage current = owner.getDictStorage();
                        if (current != storage) {
                            storageChanged.enter(inliningTarget);
                            aIter.checkStorageTransition(storage, current);
                            storage = current;
                        }
                    }
                }
            } finally {
                if (loopCount != 0) {
                    LoopNode.reportLoopCount(getIter, loopCount);
                }
            }
            return accumulator;
        }
    }

    @ValueType
    public record ResultAndOther(ObjectHashMap result, PHashingCollection other) {
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageXorCallback extends HashingStorageForEachCallback<EconomicMapStorage> {

        @Override
        public abstract EconomicMapStorage execute(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, EconomicMapStorage accumulator);

        @Specialization
        static EconomicMapStorage doGeneric(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, EconomicMapStorage acc,
                        @Cached PutNode putResultNode,
                        @Cached ObjectHashMap.RemoveNode removeResultNode,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorValue iterValue,
                        @Cached HashingStorageIteratorKeyHash iterHash) {
            Object key = iterKey.execute(inliningTarget, storage, it);
            long hash = iterHash.execute(frame, inliningTarget, storage, it);
            Object removedValue = removeResultNode.executeAssumingStableStorage(frame, inliningTarget, acc, key, hash);
            if (removedValue == null) {
                acc = (EconomicMapStorage) putResultNode.putAssumingStableStorage(frame, inliningTarget, acc, key, hash, iterValue.execute(inliningTarget, storage, it));
            }
            return acc;
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class XorIntoCollectionCallback extends HashingStorageForEachCallback<PHashingCollection> {
        @Override
        public abstract PHashingCollection execute(Frame frame, Node inliningTarget, HashingStorage src, HashingStorageIterator it, PHashingCollection dest);

        @Specialization
        static PHashingCollection toggle(Frame frame, Node inliningTarget, HashingStorage src, HashingStorageIterator it, PHashingCollection dest,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorKeyHash iterHash,
                        @Cached HashingStorageIteratorValue iterValue,
                        @Cached RemoveItemNode removeItem,
                        @Cached HashingStorageSetItemWithHash setItem,
                        @Cached InlinedBranchProfile retryProfile) {
            Object key = iterKey.execute(inliningTarget, src, it);
            Object value = iterValue.execute(inliningTarget, src, it);
            long hash = iterHash.execute(frame, inliningTarget, src, it);
            while (true) {
                try {
                    if (!(boolean) removeItem.execute(frame, inliningTarget, dest.getDictStorage(), key, hash, false, dest)) {
                        HashingStorage storage = dest.getDictStorage();
                        dest.setDictStorage(setItem.execute(frame, inliningTarget, storage, key, hash, value, dest));
                    }
                    return dest;
                } catch (StorageChangedException e) {
                    retryProfile.enter(inliningTarget);
                    TruffleSafepoint.poll(inliningTarget);
                }
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageXorIntoCollection extends Node {
        public abstract void execute(Frame frame, Node inliningTarget, PHashingCollection dest, HashingStorage source, PHashingCollection sourceOwner);

        @Specialization
        static void doIt(Frame frame, Node inliningTarget, PHashingCollection dest, HashingStorage source, PHashingCollection sourceOwner,
                        @Cached HashingStorageForEach forEach,
                        @Cached XorIntoCollectionCallback callback) {
            if (dest.getDictStorage() == source) {
                dest.setDictStorage(EmptyStorage.INSTANCE);
            } else {
                forEach.execute(frame, inliningTarget, source, sourceOwner, callback, dest);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageXor extends Node {
        abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage left, PHashingCollection leftOwner, HashingStorage right, PHashingCollection rightOwner,
                        boolean leftMayBeMutated);

        public final HashingStorage executePreservingLeft(Frame frame, Node inliningTarget, HashingStorage left, PHashingCollection leftOwner, HashingStorage right, PHashingCollection rightOwner) {
            return execute(frame, inliningTarget, left, leftOwner, right, rightOwner, false);
        }

        public final HashingStorage executeWithPrivateLeft(Frame frame, Node inliningTarget, HashingStorage left, HashingStorage right, PHashingCollection rightOwner) {
            return execute(frame, inliningTarget, left, null, right, rightOwner, true);
        }

        @Specialization
        static HashingStorage doEconomicLeft(Frame frame, Node inliningTarget, EconomicMapStorage leftStorage, @SuppressWarnings("unused") PHashingCollection leftOwner,
                        HashingStorage rightStorage, PHashingCollection rightOwner,
                        boolean leftMayBeMutated,
                        @Exclusive @Cached HashingStorageForEach forEachRight,
                        @Exclusive @Cached HashingStorageXorCallback callback) {
            if (leftStorage == rightStorage) {
                return EmptyStorage.INSTANCE;
            }
            EconomicMapStorage result = leftMayBeMutated ? leftStorage : (EconomicMapStorage) leftStorage.copy();
            return forEachRight.execute(frame, inliningTarget, rightStorage, rightOwner, callback, result);
        }

        @Fallback
        static HashingStorage doIt(Frame frame, Node inliningTarget, HashingStorage leftStorage, PHashingCollection leftOwner,
                        HashingStorage rightStorage, PHashingCollection rightOwner,
                        @SuppressWarnings("unused") boolean leftMayBeMutated,
                        @Exclusive @Cached HashingStorageForEach forEachLeft,
                        @Exclusive @Cached HashingStorageForEach forEachRight,
                        @Exclusive @Cached HashingStorageTransferItem transferItem,
                        @Exclusive @Cached HashingStorageXorCallback callback) {
            final EconomicMapStorage result = EconomicMapStorage.createWithSideEffects();

            EconomicMapStorage copiedLeft = (EconomicMapStorage) forEachLeft.execute(frame, inliningTarget, leftStorage, leftOwner, transferItem, result);
            return forEachRight.execute(frame, inliningTarget, rightStorage, rightOwner, callback, copiedLeft);
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageRemoveFromCollection extends HashingStorageForEachCallback<PHashingCollection> {
        @Override
        public abstract PHashingCollection execute(Frame frame, Node inliningTarget, HashingStorage source, HashingStorageIterator it, PHashingCollection dest);

        @Specialization
        static PHashingCollection remove(Frame frame, Node inliningTarget, HashingStorage source, HashingStorageIterator it, PHashingCollection dest,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorKeyHash iterHash,
                        @Cached RemoveItemNode removeItem,
                        @Cached InlinedBranchProfile retryProfile) {
            Object key = iterKey.execute(inliningTarget, source, it);
            long hash = iterHash.execute(frame, inliningTarget, source, it);
            DelItemNode.removeFromCollection(frame, inliningTarget, key, hash, false, dest, removeItem, retryProfile);
            return dest;
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageDiffCallback extends HashingStorageForEachCallback<ResultAndOther> {

        @Override
        public abstract ResultAndOther execute(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, ResultAndOther accumulator);

        @Specialization
        static ResultAndOther doGeneric(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, ResultAndOther acc,
                        @Cached PutNode putResultNode,
                        @Cached HashingCollectionNodes.GetItemWithHashNode getFromOther,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorKeyHash iterHash,
                        @Cached HashingStorageIteratorValue iterValue) {
            Object key = iterKey.execute(inliningTarget, storage, it);
            long hash = iterHash.execute(frame, inliningTarget, storage, it);
            Object value = iterValue.execute(inliningTarget, storage, it);
            Object otherValue = getFromOther.execute(frame, inliningTarget, acc.other(), key, hash);
            if (otherValue == null) {
                ObjectHashMap result = putResultNode.putAssumingStableStorage(frame, inliningTarget, acc.result(), key, hash, value);
                return result == acc.result() ? acc : new ResultAndOther(result, acc.other());
            }
            return acc;
        }
    }

    /**
     * {@code a-b}
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageDiff extends Node {
        public final HashingStorage executeWithFixedStorage(Frame frame, Node inliningTarget, HashingStorage a, PHashingCollection b) {
            return execute(frame, inliningTarget, a, null, b);
        }

        public abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage a, PHashingCollection aOwner, PHashingCollection b);

        @Specialization
        static HashingStorage doIt(Frame frame, Node inliningTarget, HashingStorage a, PHashingCollection aOwner, PHashingCollection b,
                        @Cached HashingStorageForEach forEachA,
                        @Cached HashingStorageDiffCallback callback) {
            final EconomicMapStorage result = EconomicMapStorage.createWithSideEffects();
            ResultAndOther acc = new ResultAndOther(result, b);
            return forEachA.execute(frame, inliningTarget, a, aOwner, callback, acc).result();
        }
    }

    /**
     * Throws {@link AbortIteration} if a key that's missing in {@code bStorage} is found.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageCompareKeysCallback extends HashingStorageForEachCallback<PHashingCollection> {

        @Override
        public abstract PHashingCollection execute(Frame frame, Node inliningTarget, HashingStorage aStorage, HashingStorageIterator it, PHashingCollection b);

        @Specialization
        static PHashingCollection doGeneric(Frame frame, Node inliningTarget, HashingStorage aStorage, HashingStorageIterator it, PHashingCollection b,
                        @Cached HashingCollectionNodes.GetItemWithHashNode getFromOther,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorKeyHash iterHash) {
            Object key = iterKey.execute(inliningTarget, aStorage, it);
            long hash = iterHash.execute(frame, inliningTarget, aStorage, it);
            Object otherValue = getFromOther.execute(frame, inliningTarget, b, key, hash);
            if (otherValue == null) {
                throw AbortIteration.INSTANCE;
            }
            return b;
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class IsKeysSubset extends Node {
        public abstract boolean execute(Frame frame, Node inliningTarget, PHashingCollection a, PHashingCollection b);

        @Specialization(guards = "sameStorage(a, b)")
        @SuppressWarnings("unused")
        static boolean doSame(PHashingCollection a, PHashingCollection b) {
            return true;
        }

        @Specialization(guards = "!sameStorage(a, b)")
        static boolean doGeneric(Frame frame, Node inliningTarget, PHashingCollection a, PHashingCollection b,
                        @Cached HashingStorageLen aLenNode,
                        @Cached HashingStorageLen bLenNode,
                        @Cached HashingStorageForEach forEachA,
                        @Cached HashingStorageCompareKeysCallback callback) {
            HashingStorage aStorage = a.getDictStorage();
            int aLen = aLenNode.execute(inliningTarget, aStorage);
            int bLen = bLenNode.execute(inliningTarget, b.getDictStorage());
            if (aLen > bLen) {
                return false;
            }
            try {
                forEachA.execute(frame, inliningTarget, aStorage, a, callback, b);
            } catch (AbortIteration ignored) {
                return false;
            }
            return true;
        }

        static boolean sameStorage(PHashingCollection a, PHashingCollection b) {
            return a.getDictStorage() == b.getDictStorage();
        }
    }

    /**
     * Throws {@link AbortIteration} if a key that's in both storages is found.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageAreDisjointCallback extends HashingStorageForEachCallback<PHashingCollection> {

        @Override
        public abstract PHashingCollection execute(Frame frame, Node inliningTarget, HashingStorage aStorage, HashingStorageIterator it, PHashingCollection b);

        @Specialization
        static PHashingCollection doGeneric(Frame frame, Node inliningTarget, HashingStorage aStorage, HashingStorageIterator it, PHashingCollection b,
                        @Cached HashingCollectionNodes.GetItemWithHashNode getFromOther,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorKeyHash iterHash) {
            Object key = iterKey.execute(inliningTarget, aStorage, it);
            long hash = iterHash.execute(frame, inliningTarget, aStorage, it);
            Object otherValue = getFromOther.execute(frame, inliningTarget, b, key, hash);
            if (otherValue != null) {
                throw AbortIteration.INSTANCE;
            }
            return b;
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    public abstract static class HashingStorageAreDisjoint extends Node {
        public abstract boolean execute(Frame frame, Node inliningTarget, PHashingCollection a, PHashingCollection b);

        @Specialization
        static boolean doGeneric(Frame frame, Node inliningTarget, PHashingCollection a, PHashingCollection b,
                        @Cached HashingStorageLen aLenNode,
                        @Cached HashingStorageLen bLenNode,
                        @Cached HashingStorageForEach forEach,
                        @Cached HashingStorageAreDisjointCallback callback) {
            HashingStorage aStorage = a.getDictStorage();
            HashingStorage bStorage = b.getDictStorage();
            int aLen = aLenNode.execute(inliningTarget, aStorage);
            int bLen = bLenNode.execute(inliningTarget, bStorage);
            try {
                if (aLen >= bLen) {
                    forEach.execute(frame, inliningTarget, bStorage, b, callback, a);
                } else {
                    forEach.execute(frame, inliningTarget, aStorage, a, callback, b);
                }
                return true;
            } catch (AbortIteration ignore) {
                return false;
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageTransferItem extends HashingStorageForEachCallback<HashingStorage> {
        @Override
        public abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage src, HashingStorageIterator it, HashingStorage destStorage);

        @Specialization
        static EconomicMapStorage economic2Economic(Frame frame, Node inliningTarget, EconomicMapStorage src, HashingStorageIterator it, EconomicMapStorage destStorage,
                        @Exclusive @Cached PutNode putNode) {
            ObjectHashMap srcMap = src;
            return (EconomicMapStorage) putNode.putAssumingStableStorage(frame, inliningTarget, destStorage, srcMap.getKey(it.index), srcMap.getHash(it.index), srcMap.getValue(it.index));
        }

        @Specialization(replaces = "economic2Economic")
        @InliningCutoff
        static HashingStorage economic2Generic(Frame frame, Node inliningTarget, EconomicMapStorage src, HashingStorageIterator it, HashingStorage destStorage,
                        @Exclusive @Cached HashingStorageSetItemWithHash setItemWithHash) {
            // Note that the point is to avoid side-effecting __hash__ call. Since the source is
            // economic map, the key may be an arbitrary object.
            ObjectHashMap srcMap = src;
            return setItemWithHash.executeAssumingStableStorage(frame, inliningTarget, destStorage, srcMap.getKey(it.index), srcMap.getHash(it.index), srcMap.getValue(it.index));
        }

        @Fallback
        @InliningCutoff
        static HashingStorage generic2Generic(Frame frame, Node inliningTarget, HashingStorage src, HashingStorageIterator it, HashingStorage destStorage,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorValue iterValue,
                        @Cached HashingStorageSetItem setItem) {
            // We know that for all other storages the key hash must be side effect free, so we can
            // just insert it leaving it up to the HashingStorageSetItem whether we need to compute
            // hash or not. Since the src is not EconomicMapStorage, we do not know the hash anyway.
            // We still pass the frame, because the insertion may trigger __eq__
            return setItem.execute(frame, inliningTarget, destStorage, iterKey.execute(inliningTarget, src, it), iterValue.execute(inliningTarget, src, it));
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageTransferItemToCollection extends HashingStorageForEachCallback<PHashingCollection> {
        @Override
        public abstract PHashingCollection execute(Frame frame, Node inliningTarget, HashingStorage src, HashingStorageIterator it, PHashingCollection dest);

        @Specialization(guards = "isEconomicMapStorage(destStorage)")
        static PHashingCollection economic2Economic(Frame frame, Node inliningTarget, EconomicMapStorage src, HashingStorageIterator it, PHashingCollection dest,
                        @Bind("dest.getDictStorage()") HashingStorage destStorage,
                        @Cached PutNode putNode,
                        @Cached InlinedBranchProfile updateProfile,
                        @Cached InlinedBranchProfile retryProfile,
                        @Exclusive @Cached HashingCollectionNodes.SetItemWithHashNode setItem) {
            int index = it.index;
            Object key = src.getKey(index);
            Object value = it.currentValue;
            long hash = src.getHash(index);
            try {
                ObjectHashMap result = putNode.executeChecked(frame, inliningTarget, (EconomicMapStorage) destStorage, key, hash, value, dest, destStorage);
                if (result != destStorage) {
                    updateProfile.enter(inliningTarget);
                    dest.setDictStorage(result);
                }
            } catch (StorageChangedException e) {
                // Retry with the captured entry because the callback may also have changed the source.
                retryProfile.enter(inliningTarget);
                TruffleSafepoint.poll(inliningTarget);
                setItem.execute(frame, inliningTarget, dest, key, hash, value);
            }
            return dest;
        }

        static boolean isEconomicMapStorage(HashingStorage storage) {
            return storage instanceof EconomicMapStorage;
        }

        @Fallback
        static PHashingCollection transfer(Frame frame, Node inliningTarget, HashingStorage src, HashingStorageIterator it, PHashingCollection dest,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorValue iterValue,
                        @Cached HashingStorageIteratorKeyHash iterHash,
                        @Exclusive @Cached HashingCollectionNodes.SetItemWithHashNode setItem) {
            Object key = iterKey.execute(inliningTarget, src, it);
            Object value = iterValue.execute(inliningTarget, src, it);
            long hash = iterHash.execute(frame, inliningTarget, src, it);
            setItem.execute(frame, inliningTarget, dest, key, hash, value);
            return dest;
        }
    }

    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    public abstract static class HashingStorageAddAllToCollection extends Node {
        public final void executeWithFixedStorage(Frame frame, Node inliningTarget, HashingStorage source, PHashingCollection dest) {
            execute(frame, inliningTarget, source, null, dest);
        }

        public abstract void execute(Frame frame, Node inliningTarget, HashingStorage source, PHashingCollection sourceOwner, PHashingCollection dest);

        public static void executeUncachedWithFixedStorage(HashingStorage source, PHashingCollection dest) {
            HashingStorageAddAllToCollectionNodeGen.getUncached().executeWithFixedStorage(null, null, source, dest);
        }

        @Specialization
        static void doIt(Frame frame, Node inliningTarget, HashingStorage source, PHashingCollection sourceOwner, PHashingCollection dest,
                        @Cached HashingStorageForEach forEach,
                        @Cached HashingStorageTransferItemToCollection transferItem) {
            if (source != dest.getDictStorage()) {
                forEach.execute(frame, inliningTarget, source, sourceOwner, transferItem, dest);
            }
        }
    }

    @GenerateUncached
    @GenerateInline(inlineByDefault = true)
    public abstract static class HashingStorageAddAllToOther extends Node {

        /**
         * The caller must use dest.setDictStorage(result)
         */
        public static HashingStorage executeUncachedWithFixedStorage(HashingStorage source, HashingStorage dest) {
            return HashingStorageAddAllToOtherNodeGen.getUncached().executeWithFixedStorage(null, null, source, dest);
        }

        @NeverDefault
        public static HashingStorageAddAllToOther create() {
            return HashingStorageAddAllToOtherNodeGen.create();
        }

        public final HashingStorage executeCachedWithFixedStorage(Frame frame, HashingStorage source, HashingStorage dest) {
            return executeWithFixedStorage(frame, this, source, dest);
        }

        public final HashingStorage executeWithFixedStorage(Frame frame, Node inliningTarget, HashingStorage source, HashingStorage dest) {
            return execute(frame, inliningTarget, source, null, dest);
        }

        /** The destination is a private result. The caller must keep the returned storage. */
        public abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage source, PHashingCollection sourceOwner, HashingStorage dest);

        @Specialization(guards = "source == dest")
        @SuppressWarnings("unused")
        static HashingStorage doIdentical(Frame frame, HashingStorage source, PHashingCollection sourceOwner, HashingStorage dest) {
            return dest;
        }

        @Specialization(guards = "source != dest")
        static HashingStorage doIt(Frame frame, Node inliningTarget, HashingStorage source, PHashingCollection sourceOwner, HashingStorage dest,
                        @Cached HashingStorageForEach forEach,
                        @Cached HashingStorageTransferItem transferItem) {
            return forEach.execute(frame, inliningTarget, source, sourceOwner, transferItem, dest);
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class HashingStorageAddKeywords extends Node {
        public abstract void execute(Frame frame, Node inliningTarget, PKeyword[] keywords, Object dest);

        @Specialization
        static void doIt(Frame frame, Node inliningTarget, PKeyword[] keywords, Object dest,
                        @Cached HashingCollectionNodes.SetItemNode setItem,
                        @Cached InlinedLoopConditionProfile loopProfile) {
            loopProfile.profileCounted(inliningTarget, keywords.length);
            for (int i = 0; loopProfile.inject(inliningTarget, i < keywords.length); i++) {
                PKeyword keyword = keywords[i];
                setItem.execute(frame, inliningTarget, dest, keyword.getName(), keyword.getValue());
            }
            LoopNode.reportLoopCount(inliningTarget, keywords.length);
        }
    }
}
