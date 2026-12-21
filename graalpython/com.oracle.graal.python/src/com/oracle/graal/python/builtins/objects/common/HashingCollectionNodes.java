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

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodesFactory.CachedGetItemNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodesFactory.DelItemNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodesFactory.GetClonedHashingStorageNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodesFactory.GetItemNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodesFactory.GetItemWithHashNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodesFactory.SetItemNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodesFactory.SetItemWithHashNodeGen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageCopy;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetItemWithHash;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKey;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorNext;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageSetItem;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageSetItemWithHash;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.RemoveItemNode;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap.PutNode;
import com.oracle.graal.python.builtins.objects.common.PHashingCollection.StorageChangedException;
import com.oracle.graal.python.builtins.objects.dict.DictNodes;
import com.oracle.graal.python.builtins.objects.dict.PDictView;
import com.oracle.graal.python.builtins.objects.set.PBaseSet;
import com.oracle.graal.python.lib.IteratorExhausted;
import com.oracle.graal.python.lib.PyIterNextNode;
import com.oracle.graal.python.lib.PyObjectGetIter;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.attributes.ReadAttributeFromPythonObjectNode;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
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
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.profiles.InlinedLoopConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

public abstract class HashingCollectionNodes {

    /**
     * Equivalent to the various {@code PyDict_GetItem*} functions for dictionaries. CPython casts
     * the dictionary to {@code PyDictObject} internally, so callers of these APIs can pass a
     * {@code PDict} directly. Returns {@code null} when the key is not present.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    public abstract static class GetItemNode extends Node {
        public abstract Object execute(Frame frame, Node inliningTarget, Object collection, Object key);

        public abstract Object execute(Frame frame, Node inliningTarget, PHashingCollection collection, Object key);

        public final boolean hasKey(Frame frame, Node inliningTarget, Object collection, Object key) {
            return execute(frame, inliningTarget, collection, key) != null;
        }

        public static Object executeUncached(PHashingCollection collection, Object key) {
            return GetItemNodeGen.getUncached().execute(null, null, collection, key);
        }

        @Specialization(guards = "isDynamicStorage(collection)")
        static Object doDynamicString(Node inliningTarget, PHashingCollection collection, TruffleString key,
                        @Cached ReadAttributeFromPythonObjectNode readKey,
                        @Cached InlinedConditionProfile noValueProfile) {
            return DynamicObjectStorage.GetItemNode.string(inliningTarget, (DynamicObjectStorage) collection.getDictStorage(), key, readKey, noValueProfile);
        }

        @Specialization(guards = "!isDynamicStorage(collection) || !isTruffleString(key)")
        static Object doManaged(Frame frame, Node inliningTarget, PHashingCollection collection, Object key,
                        @Cached PyObjectHashNode hashNode,
                        @Cached GetItemWithHashNode getItem) {
            // The hash callback can replace the storage. The next node reads it after hashing.
            return getItem.execute(frame, inliningTarget, collection, key, hashNode.execute(frame, inliningTarget, key));
        }

        @Fallback
        static Object doForeign(Node inliningTarget, Object collection, Object key,
                        @Cached DictNodes.GetDictStorageNode getStorageNode,
                        @Cached ForeignHashingStorage.GetNode getItem) {
            return getItem.execute(inliningTarget, (ForeignHashingStorage) getStorageNode.execute(inliningTarget, collection), key);
        }

        static boolean isDynamicStorage(PHashingCollection collection) {
            return collection.getDictStorage() instanceof DynamicObjectStorage;
        }
    }

    @GenerateInline(false)
    @GenerateUncached
    public abstract static class CachedGetItemNode extends Node {
        public abstract Object execute(Frame frame, Object collection, Object key);

        @Specialization
        static Object doIt(Frame frame, Object collection, Object key,
                        @Bind Node inliningTarget,
                        @Cached GetItemNode getItem) {
            return getItem.execute(frame, inliningTarget, collection, key);
        }

        @NeverDefault
        public static CachedGetItemNode create() {
            return CachedGetItemNodeGen.create();
        }

        public static CachedGetItemNode getUncached() {
            return CachedGetItemNodeGen.getUncached();
        }
    }

    /**
     * Keep attribute reads small enough for host inlining. String hashing cannot call Python,
     * but key comparison can replace the storage, so the hashed lookup still needs the owner.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(GetItemNode.class)
    public abstract static class GetItemStringKeyNode extends Node {
        public abstract Object execute(Frame frame, Node inliningTarget, PHashingCollection collection, TruffleString key);

        @Specialization(guards = "isDynamicStorage(collection)")
        static Object doDynamicString(Node inliningTarget, PHashingCollection collection, TruffleString key,
                        @Cached ReadAttributeFromPythonObjectNode readKey,
                        @Cached InlinedConditionProfile noValueProfile) {
            return GetItemNode.doDynamicString(inliningTarget, collection, key, readKey, noValueProfile);
        }

        @Fallback
        static Object doHashed(Frame frame, Node inliningTarget, PHashingCollection collection, TruffleString key,
                        @Cached TruffleString.HashCodeNode hashCodeNode,
                        @Cached GetItemWithHashNode getItem) {
            return getItem.execute(frame, inliningTarget, collection, key, PyObjectHashNode.hash(key, hashCodeNode));
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class GetItemWithHashNode extends Node {
        public static GetItemWithHashNode getUncached() {
            return GetItemWithHashNodeGen.getUncached();
        }

        public abstract Object execute(Frame frame, Node inliningTarget, PHashingCollection collection, Object key, long hash);

        @Specialization
        static Object doManaged(Frame frame, Node inliningTarget, PHashingCollection collection, Object key, long hash,
                        @Cached HashingStorageGetItemWithHash getItem,
                        @Cached InlinedBranchProfile retryProfile) {
            while (true) {
                try {
                    return getItem.execute(frame, inliningTarget, collection.getDictStorage(), key, hash, collection);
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
    public abstract static class SetItemWithHashNode extends Node {
        public static SetItemWithHashNode getUncached() {
            return SetItemWithHashNodeGen.getUncached();
        }

        public abstract void execute(Frame frame, Node inliningTarget, Object collection, Object key, long hash, Object value);

        @Specialization
        static void doManaged(Frame frame, Node inliningTarget, PHashingCollection collection, Object key, long hash, Object value,
                        @Exclusive @Cached HashingStorageSetItemWithHash setItem,
                        @Cached InlinedBranchProfile retryProfile,
                        @Cached InlinedBranchProfile updateProfile) {
            while (true) {
                HashingStorage storage = collection.getDictStorage();
                try {
                    HashingStorage result = setItem.execute(frame, inliningTarget, storage, key, hash, value, collection);
                    if (result != storage) {
                        updateProfile.enter(inliningTarget);
                        collection.setDictStorage(result);
                    }
                    return;
                } catch (StorageChangedException e) {
                    retryProfile.enter(inliningTarget);
                    TruffleSafepoint.poll(inliningTarget);
                }
            }
        }

        @Fallback
        static void doForeign(Node inliningTarget, Object collection, Object key, long hash, Object value,
                        @Cached DictNodes.GetDictStorageNode getStorageNode,
                        @Cached ForeignHashingStorage.PutNode setItem) {
            setItem.execute(inliningTarget, (ForeignHashingStorage) getStorageNode.execute(inliningTarget, collection), key, value);
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class DelItemNode extends Node {
        public static boolean executeUncached(PHashingCollection collection, Object key) {
            return DelItemNodeGen.getUncached().execute(null, null, collection, key);
        }

        public static Object executePopUncached(PHashingCollection collection, Object key) {
            return DelItemNodeGen.getUncached().executePop(null, null, collection, key);
        }

        public final boolean execute(Node inliningTarget, PHashingCollection collection, TruffleString key) {
            return execute(null, inliningTarget, collection, key);
        }

        public final boolean execute(Frame frame, Node inliningTarget, Object collection, Object key) {
            return (boolean) executeImpl(frame, inliningTarget, collection, key, false);
        }

        public final Object executePop(Frame frame, Node inliningTarget, Object collection, Object key) {
            return executeImpl(frame, inliningTarget, collection, key, true);
        }

        abstract Object executeImpl(Frame frame, Node inliningTarget, Object collection, Object key, boolean needsValue);

        @Specialization
        static Object doManaged(Frame frame, Node inliningTarget, PHashingCollection collection, Object key, boolean needsValue,
                        @Cached PyObjectHashNode hashNode,
                        @Cached RemoveItemNode removeItem,
                        @Cached InlinedBranchProfile retryProfile) {
            CompilerAsserts.partialEvaluationConstant(needsValue);
            // The hash callback can replace the storage. Retrying an equality probe reuses this hash.
            long hash = hashNode.execute(frame, inliningTarget, key);
            return removeFromCollection(frame, inliningTarget, key, hash, needsValue, collection, removeItem, retryProfile);
        }

        @Fallback
        static Object doForeign(Node inliningTarget, Object collection, Object key, boolean needsValue,
                        @Cached DictNodes.GetDictStorageNode getStorageNode,
                        @Cached ForeignHashingStorage.RemoveNode removeNode,
                        @Cached ForeignHashingStorage.PopNode popNode) {
            CompilerAsserts.partialEvaluationConstant(needsValue);
            var storage = (ForeignHashingStorage) getStorageNode.execute(inliningTarget, collection);
            if (needsValue) {
                return popNode.execute(inliningTarget, storage, key);
            }
            return removeNode.execute(inliningTarget, storage, key);
        }

        static Object removeFromCollection(Frame frame, Node inliningTarget, Object key, long hash, boolean needsValue, PHashingCollection collection,
                        RemoveItemNode removeItem, InlinedBranchProfile retryProfile) {
            while (true) {
                try {
                    return removeItem.execute(frame, inliningTarget, collection.getDictStorage(), key, hash, needsValue, collection);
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
    public abstract static class PopItemWithHashNode extends Node {
        public abstract Object execute(Frame frame, Node inliningTarget, PHashingCollection collection, Object key, long hash);

        @Specialization
        static Object doManaged(Frame frame, Node inliningTarget, PHashingCollection collection, Object key, long hash,
                        @Cached RemoveItemNode removeItem,
                        @Cached InlinedBranchProfile retryProfile) {
            return DelItemNode.removeFromCollection(frame, inliningTarget, key, hash, true, collection, removeItem, retryProfile);
        }
    }

    /**
     * Equivalent to {@code PyDict_SetItem} and {@code PyDict_SetItemString} for dictionaries.
     * CPython casts the dictionary to {@code PyDictObject} internally, so callers of these APIs
     * can pass a {@code PDict} directly.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    public abstract static class SetItemNode extends PNodeWithContext {
        public abstract void execute(Frame frame, Node inliningTarget, Object c, Object key, Object value);

        public final void execute(Node inliningTarget, PHashingCollection collection, TruffleString key, Object value) {
            execute(null, inliningTarget, collection, key, value);
        }

        public static void executeUncached(PHashingCollection collection, Object key, Object value) {
            getUncached().execute(null, null, collection, key, value);
        }

        @Specialization(guards = "isDynamicStorage(collection)")
        static void doDynamicString(Node inliningTarget, PHashingCollection collection, TruffleString key, Object value,
                        @Exclusive @Cached HashingStorageSetItem setItem,
                        @Cached InlinedBranchProfile updateProfile) {
            HashingStorage storage = collection.getDictStorage();
            HashingStorage result = setItem.execute(inliningTarget, storage, key, value);
            if (result != storage) {
                updateProfile.enter(inliningTarget);
                collection.setDictStorage(result);
            }
        }

        @Specialization
        static void doManaged(Frame frame, Node inliningTarget, PHashingCollection collection, Object key, Object value,
                        @Cached PyObjectHashNode hashNode,
                        @Cached SetItemWithHashNode setItem) {
            setItem.execute(frame, inliningTarget, collection, key, hashNode.execute(frame, inliningTarget, key), value);
        }

        static boolean isDynamicStorage(PHashingCollection collection) {
            return GetItemNode.isDynamicStorage(collection);
        }

        @Fallback
        static void doSetItem(Frame frame, Node inliningTarget, Object c, Object key, Object value,
                        @Cached DictNodes.GetDictStorageNode getStorageNode,
                        @Cached DictNodes.UpdateDictStorageNode updateStorageNode,
                        @Exclusive @Cached HashingStorageSetItem setItem) {
            var storage = getStorageNode.execute(inliningTarget, c);
            var newStorage = setItem.execute(frame, inliningTarget, storage, key, value);
            updateStorageNode.execute(inliningTarget, c, storage, newStorage);
        }

        @NeverDefault
        public static SetItemNode getUncached() {
            return SetItemNodeGen.getUncached();
        }
    }

    @GenerateInline(false)
    @GenerateUncached
    public abstract static class CachedSetItemNode extends Node {
        public abstract void execute(Frame frame, Object collection, Object key, Object value);

        @Specialization
        static void doIt(Frame frame, Object collection, Object key, Object value,
                        @Bind Node inliningTarget,
                        @Cached SetItemNode setItem) {
            setItem.execute(frame, inliningTarget, collection, key, value);
        }
    }

    @GenerateInline
    @GenerateCached(false)
    @ImportStatic({PGuards.class})
    abstract static class SetValueHashingStorageNode extends PNodeWithContext {
        abstract HashingStorage execute(VirtualFrame frame, Node inliningTarget, HashingStorage iterator, Object value);

        @Specialization
        static HashingStorage doEconomicStorage(VirtualFrame frame, Node inliningTarget, EconomicMapStorage map, Object value,
                        @Exclusive @Cached ObjectHashMap.PutNode putNode,
                        @Exclusive @Cached InlinedLoopConditionProfile loopProfile) {
            // We want to avoid calling __hash__() during map.put
            map.setValueForAllKeys(frame, inliningTarget, value, putNode, loopProfile);
            return map;
        }

        // @Exclusive for truffle-interpreted-performance
        @Specialization(guards = "!isEconomicMapStorage(map)")
        @InliningCutoff
        static HashingStorage doGeneric(VirtualFrame frame, Node inliningTarget, HashingStorage map, Object value,
                        @Cached HashingStorageSetItem setItem,
                        @Cached HashingStorageGetIterator getIterator,
                        @Cached HashingStorageIteratorNext itNext,
                        @Cached HashingStorageIteratorKey itKey,
                        @Exclusive @Cached PutNode putNode,
                        @Exclusive @Cached InlinedLoopConditionProfile loopProfile) {
            HashingStorageIterator it = getIterator.execute(inliningTarget, map);
            while (itNext.execute(inliningTarget, map, it)) {
                Object key = itKey.execute(inliningTarget, map, it);
                HashingStorage newStorage = setItem.execute(frame, inliningTarget, map, key, value);
                if (newStorage != map) {
                    // when the storage changes, the iterator state is not a reliable cursor
                    // anymore and we need to restart.
                    if (newStorage instanceof EconomicMapStorage mapStorage) {
                        mapStorage.setValueForAllKeys(frame, inliningTarget, value, putNode, loopProfile);
                        return mapStorage;
                    } else {
                        throw CompilerDirectives.shouldNotReachHere("We only generalize to EconomicMapStorage");
                    }
                }
            }
            return map;
        }

        protected static boolean isEconomicMapStorage(Object o) {
            return o instanceof EconomicMapStorage;
        }
    }

    /**
     * Gets clone of the keys of the storage with all values set to given value or (when used to
     * create a set or frozenset) to NO_VALUE.
     */
    @GenerateInline(inlineByDefault = true)
    public abstract static class GetClonedHashingStorageNode extends PNodeWithContext {
        protected abstract HashingStorage execute(VirtualFrame frame, Node inliningTarget, Object iterator, Object value);

        /**
         * Gets clone of the keys of the storage with all values either set to given value or, if
         * that is PNone.NO_VALUE, all values set to PNone.NONE. Use this method to clone into a
         * dict or other object where the values may be accessible from Python to avoid a)
         * PNone.NO_VALUE leaking to Python.
         */
        public final HashingStorage getForDictionaries(VirtualFrame frame, Node inliningTarget, Object iterator, Object value) {
            return execute(frame, inliningTarget, iterator, value == PNone.NO_VALUE ? PNone.NONE : value);
        }

        /**
         * Gets a clone of the keys of the storage with all values set to NO_VALUE. This must be
         * used *only* to create new storages for use in sets and frozensets where the values cannot
         * be accessed from user code.
         */
        public final HashingStorage getForSets(VirtualFrame frame, Node inliningTarget, Object iterator) {
            return execute(frame, inliningTarget, iterator, PNone.NO_VALUE);
        }

        /**
         * IMPORTANT: Only for sets and frozensets.
         *
         * @see #getForSets(VirtualFrame, Node, Object)
         */
        public final HashingStorage getForSetsCached(VirtualFrame frame, Object iterator) {
            return execute(frame, null, iterator, PNone.NO_VALUE);
        }

        // This for cloning sets (we come here from doNoValue or doNoValueCached). If we clone from
        // some other PHashingCollection, we would hold on to keys in the sets, and if we were to
        // clone for some other PHashingCollection (not PBaseSet), we might leak NO_VALUE into user
        // code.
        @Specialization(guards = "isNoValue(givenValue)")
        static HashingStorage doSet(Node inliningTarget, PBaseSet other, @SuppressWarnings("unused") Object givenValue,
                        @Cached HashingStorageCopy copyNode) {
            return copyNode.execute(inliningTarget, other.getDictStorage());
        }

        @Specialization(guards = "canCloneStorage(other, givenValue)", replaces = "doSet")
        static HashingStorage doHashingCollection(VirtualFrame frame, PHashingCollection other, Object givenValue,
                        @Shared @Cached(inline = false) GetClonedHashingCollectionNode hashingCollectionNode) {
            Object value = givenValue == PNone.NO_VALUE ? PNone.NONE : givenValue;
            return hashingCollectionNode.execute(frame, other.getDictStorage(), value);
        }

        protected static boolean canCloneStorage(PHashingCollection other, Object givenValue) {
            // Set constructors ignore set subclass iterators; dict.fromkeys must honor them.
            return PGuards.isBuiltinHashingCollection(other) || (givenValue == PNone.NO_VALUE && other instanceof PBaseSet);
        }

        @Specialization
        static HashingStorage doPDictView(VirtualFrame frame, PDictView.PDictKeysView other, Object givenValue,
                        @Shared @Cached(inline = false) GetClonedHashingCollectionNode hashingCollectionNode) {
            Object value = givenValue == PNone.NO_VALUE ? PNone.NONE : givenValue;
            return hashingCollectionNode.execute(frame, other.getWrappedStorage(), value);
        }

        @Fallback
        @InliningCutoff
        static HashingStorage doIterable(VirtualFrame frame, Node inliningTarget, Object other, Object value,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode nextNode,
                        @Exclusive @Cached HashingStorageSetItem setStorageItem) {
            HashingStorage curStorage = EmptyStorage.INSTANCE;
            Object iterator = getIter.execute(frame, inliningTarget, other);
            Object val = value == PNone.NO_VALUE ? PNone.NONE : value;
            while (true) {
                Object key;
                try {
                    key = nextNode.execute(frame, inliningTarget, iterator);
                } catch (IteratorExhausted e) {
                    return curStorage;
                }
                curStorage = setStorageItem.execute(frame, inliningTarget, curStorage, key, val);
            }
        }

        @NeverDefault
        public static GetClonedHashingStorageNode create() {
            return GetClonedHashingStorageNodeGen.create();
        }

        @GenerateInline(false) // Intentionally lazy
        abstract static class GetClonedHashingCollectionNode extends Node {
            abstract HashingStorage execute(VirtualFrame frame, HashingStorage other, Object value);

            @Specialization
            static HashingStorage doHashingCollection(VirtualFrame frame, HashingStorage other, Object value,
                            @Bind Node inliningTarget,
                            @Cached SetValueHashingStorageNode setValue,
                            @Cached HashingStorageCopy copyNode) {
                assert !PGuards.isNoValue(value);
                HashingStorage storage = copyNode.execute(inliningTarget, other);
                storage = setValue.execute(frame, inliningTarget, storage, value);
                return storage;
            }
        }
    }

    /**
     * Returns {@link HashingStorage} with the same keys as the given iterator. There is no
     * guarantee about the values!
     *
     * @see com.oracle.graal.python.builtins.objects.dict.DictNodes.GetDictStorageNode
     */
    @GenerateInline(inlineByDefault = true)
    public abstract static class GetSetStorageNode extends PNodeWithContext {

        public abstract HashingStorage execute(VirtualFrame frame, Node inliningTarget, Object iterator);

        public final HashingStorage executeCached(VirtualFrame frame, Object iterator) {
            return execute(frame, this, iterator);
        }

        @Specialization
        static HashingStorage doHashingCollection(PHashingCollection other) {
            return other.getDictStorage();
        }

        @Specialization
        static HashingStorage doPDictView(PDictView.PDictKeysView other) {
            return other.getWrappedStorage();
        }

        @Specialization(guards = {"!isPHashingCollection(other)", "!isDictKeysView(other)"})
        @InliningCutoff
        static HashingStorage doGeneric(VirtualFrame frame, Node inliningTarget, Object other,
                        @Cached GetClonedHashingStorageNode getHashingStorageNode) {
            return getHashingStorageNode.getForSets(frame, inliningTarget, other);
        }
    }

    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    public abstract static class GetDictViewCollectionNode extends Node {
        public abstract PHashingCollection execute(Node inliningTarget, PDictView view);

        @Specialization(guards = "isPHashingCollection(dict)")
        static PHashingCollection doManaged(PDictView view,
                        @Bind("view.getWrappedDict()") Object dict) {
            return (PHashingCollection) dict;
        }

        @Specialization
        static PHashingCollection doForeign(PDictView view,
                        @Bind PythonLanguage language) {
            return PFactory.createDict(language, view.getWrappedStorage());
        }
    }

    /**
     * Keeps the owner available for lookups on a live collection. Other iterables become
     * temporary sets.
     */
    @GenerateInline
    @GenerateCached(false)
    public abstract static class GetSetLookupOperandNode extends Node {
        public abstract PHashingCollection execute(VirtualFrame frame, Node inliningTarget, Object operand);

        @Specialization
        static PHashingCollection doCollection(PHashingCollection operand) {
            return operand;
        }

        @Specialization
        static PHashingCollection doKeysView(Node inliningTarget, PDictView.PDictKeysView view,
                        @Cached GetDictViewCollectionNode getCollection) {
            return getCollection.execute(inliningTarget, view);
        }

        @Fallback
        @InliningCutoff
        static PHashingCollection doIterable(VirtualFrame frame, Node inliningTarget, Object operand,
                        @Bind PythonLanguage language,
                        @Cached GetClonedHashingStorageNode getStorage) {
            return PFactory.createSet(language, getStorage.getForSets(frame, inliningTarget, operand));
        }
    }

    /**
     * CPython's set symmetric_difference_update uses stored hashes for exact sets and dicts, but
     * first materializes other iterables, including dict views, as a temporary set.
     */
    @GenerateInline(inlineByDefault = true)
    public abstract static class GetSetStorageForXorNode extends PNodeWithContext {

        public abstract HashingStorage execute(VirtualFrame frame, Node inliningTarget, Object iterator);

        @Specialization
        static HashingStorage doHashingCollection(PHashingCollection other) {
            return other.getDictStorage();
        }

        @Specialization(guards = "!isPHashingCollection(other)")
        @InliningCutoff
        static HashingStorage doGeneric(VirtualFrame frame, Node inliningTarget, Object other,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode nextNode,
                        @Exclusive @Cached HashingStorageSetItem setStorageItem) {
            HashingStorage curStorage = EmptyStorage.INSTANCE;
            Object iterator = getIter.execute(frame, inliningTarget, other);
            while (true) {
                Object key;
                try {
                    key = nextNode.execute(frame, inliningTarget, iterator);
                } catch (IteratorExhausted e) {
                    return curStorage;
                }
                curStorage = setStorageItem.execute(frame, inliningTarget, curStorage, key, PNone.NONE);
            }
        }
    }

}
