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
package com.oracle.graal.python.builtins.objects.set;

import static com.oracle.graal.python.runtime.exception.PythonErrorType.TypeError;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage;
import com.oracle.graal.python.builtins.objects.common.EmptyStorage;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetSetStorageNode;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageCopy;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageDelItem;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageDiff;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageForEach;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageForEachCallback;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetItemWithHash;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKey;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKeyHash;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageLen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.ResultAndOther;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap.PutNode;
import com.oracle.graal.python.lib.IteratorExhausted;
import com.oracle.graal.python.lib.PyIterNextNode;
import com.oracle.graal.python.lib.PyObjectGetIter;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryBuiltinNode;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.truffle.api.bytecode.OperationProxy;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;

public abstract class SetNodes {

    @GenerateUncached
    @GenerateInline(false)       // footprint reduction 116 -> 98
    public abstract static class ConstructSetNode extends PNodeWithContext {
        public abstract PSet execute(Frame frame, Object value);

        @Specialization(guards = "isNoValue(none)")
        static PSet set(@SuppressWarnings("unused") PNone none,
                        @Bind PythonLanguage language) {
            return PFactory.createSet(language);
        }

        @Specialization(guards = "!isNoValue(iterable)")
        static PSet setIterable(VirtualFrame frame, Object iterable,
                        @Bind Node inliningTarget,
                        @Bind PythonLanguage language,
                        @Exclusive @Cached HashingCollectionNodes.SetItemNode setItemNode,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode nextNode) {
            PSet set = PFactory.createSet(language);
            Object iterator = getIter.execute(frame, inliningTarget, iterable);
            while (true) {
                Object next;
                try {
                    next = nextNode.execute(frame, inliningTarget, iterator);
                } catch (IteratorExhausted e) {
                    return set;
                }
                setItemNode.execute(frame, inliningTarget, set, next, PNone.NONE);
            }
        }

        @Fallback
        static PSet setObject(Object value,
                        @Bind Node inliningTarget) {
            throw PRaiseNode.raiseStatic(inliningTarget, TypeError, ErrorMessages.OBJ_NOT_ITERABLE, value);
        }

        @NeverDefault
        public static ConstructSetNode create() {
            return SetNodesFactory.ConstructSetNodeGen.create();
        }

        public static ConstructSetNode getUncached() {
            return SetNodesFactory.ConstructSetNodeGen.getUncached();
        }
    }

    @GenerateUncached
    @OperationProxy.Proxyable(storeBytecodeIndex = true, allowUncached = true)
    @GenerateInline(false)       // footprint reduction 92 -> 73
    public abstract static class AddNode extends PNodeWithContext {
        public abstract void execute(Frame frame, PSet self, Object o);

        @Specialization
        public static void add(VirtualFrame frame, PSet self, Object o,
                        @Bind Node inliningTarget,
                        @Cached HashingCollectionNodes.SetItemNode setItemNode) {
            setItemNode.execute(frame, inliningTarget, self, o, PNone.NONE);
        }

        @NeverDefault
        public static AddNode create() {
            return SetNodesFactory.AddNodeGen.create();
        }

        public static AddNode getUncached() {
            return SetNodesFactory.AddNodeGen.getUncached();
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class IntersectKeysCallback extends HashingStorageForEachCallback<ResultAndOther> {

        @Override
        public abstract ResultAndOther execute(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, ResultAndOther accumulator);

        @Specialization
        static ResultAndOther doGeneric(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, ResultAndOther acc,
                        @Cached PutNode putResultNode,
                        @Cached HashingStorageGetItemWithHash getFromOther,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorKeyHash iterHash) {
            Object key = iterKey.execute(inliningTarget, storage, it);
            long hash = iterHash.execute(frame, inliningTarget, storage, it);
            Object otherValue = getFromOther.execute(frame, inliningTarget, acc.other(), key, hash);
            if (otherValue != null) {
                putResultNode.put(frame, inliningTarget, acc.result(), key, hash, PNone.NONE);
            }
            return acc;
        }
    }

    /**
     * Intersect keys for a set result without retaining values from the source storages.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class IntersectKeysNode extends Node {
        public abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage a, HashingStorage b);

        @Specialization
        static HashingStorage doIt(Frame frame, Node inliningTarget, HashingStorage aStorage, HashingStorage bStorage,
                        @Cached HashingStorageForEach forEachA,
                        @Cached IntersectKeysCallback callback) {
            final EconomicMapStorage result = EconomicMapStorage.createWithSideEffects();
            ResultAndOther acc = new ResultAndOther(result, bStorage);
            forEachA.execute(frame, inliningTarget, aStorage, callback, acc);
            return result;
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class IntersectSmallerStorageNode extends Node {
        // The result takes keys from the iterated storage. Prefer the first argument on ties.
        public abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage first, HashingStorage second);

        @Specialization
        static HashingStorage intersect(Frame frame, Node inliningTarget, HashingStorage first, HashingStorage second,
                        @Cached HashingStorageLen lenNode,
                        @Cached InlinedConditionProfile swapProfile,
                        @Cached IntersectKeysNode intersectNode) {
            if (swapProfile.profile(inliningTarget, lenNode.execute(inliningTarget, first) > lenNode.execute(inliningTarget, second))) {
                HashingStorage originalFirst = first;
                first = second;
                second = originalFirst;
            }
            return intersectNode.execute(frame, inliningTarget, first, second);
        }
    }

    @GenerateInline
    @GenerateCached(false)
    abstract static class IntersectOperandNode extends Node {
        abstract HashingStorage execute(VirtualFrame frame, Node inliningTarget, HashingStorage left, Object other, boolean copyLeft);

        @Specialization
        static HashingStorage intersectSet(VirtualFrame frame, Node inliningTarget, HashingStorage left, PBaseSet other,
                        @SuppressWarnings("unused") boolean copyLeft,
                        @Cached IntersectSmallerStorageNode intersectNode) {
            return intersectNode.execute(frame, inliningTarget, other.getDictStorage(), left);
        }

        @Fallback
        static HashingStorage intersectIterable(VirtualFrame frame, Node inliningTarget, HashingStorage left, Object other, boolean copyLeft,
                        @Cached HashingStorageCopy copyNode,
                        @Cached GetSetStorageNode getOther,
                        @Cached IntersectKeysNode intersectNode) {
            // Materializing the iterable can run Python code that mutates the receiver.
            HashingStorage storage = copyLeft ? copyNode.execute(inliningTarget, left) : left;
            return intersectNode.execute(frame, inliningTarget, storage, getOther.execute(frame, inliningTarget, other));
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class DifferenceUpdateNode extends Node {

        abstract void execute(Frame frame, Node inliningTarget, PSet self, HashingStorage other);

        @Specialization
        static void update(Frame frame, Node inliningTarget, PSet self, HashingStorage other,
                        @Cached HashingStorageForEach forEach,
                        @Cached RemoveKeysCallback removeKeys,
                        @Cached HashingStorageDiff diff,
                        @Cached InlinedConditionProfile otherEmptyProfile,
                        @Cached InlinedConditionProfile sameStorageProfile,
                        @Cached InlinedConditionProfile removeInPlaceProfile,
                        @Cached InlinedConditionProfile storageNonEmptyProfile) {
            HashingStorage storage = self.getDictStorage();
            if (otherEmptyProfile.profile(inliningTarget, other == EmptyStorage.INSTANCE || other instanceof EconomicMapStorage map && map.size() == 0)) {
                return;
            }
            if (sameStorageProfile.profile(inliningTarget, storage == other)) {
                self.setDictStorage(EmptyStorage.INSTANCE);
            } else if (removeInPlaceProfile.profile(inliningTarget,
                            storage instanceof EconomicMapStorage left && other instanceof EconomicMapStorage right && right.getUsedHashes() < left.size())) {
                forEach.execute(frame, inliningTarget, other, removeKeys, self);
            } else if (storageNonEmptyProfile.profile(inliningTarget, storage != EmptyStorage.INSTANCE)) {
                self.setDictStorage(diff.execute(frame, inliningTarget, storage, other));
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    abstract static class RemoveKeysCallback extends HashingStorageForEachCallback<PSet> {

        @Override
        public abstract PSet execute(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, PSet self);

        @Specialization
        static PSet removeKey(Frame frame, Node inliningTarget, HashingStorage other, HashingStorageIterator cursor, PSet self,
                        @Cached HashingStorageIteratorKey keyNode,
                        @Cached HashingStorageIteratorKeyHash hashNode,
                        @Cached ObjectHashMap.RemoveNode removeNode,
                        @Cached HashingStorageDelItem delItem,
                        @Cached InlinedConditionProfile emptyStorageProfile,
                        @Cached InlinedConditionProfile economicMapProfile) {
            Object key = keyNode.execute(inliningTarget, other, cursor);
            long hash = hashNode.execute(frame, inliningTarget, other, cursor);
            HashingStorage storage;
            do {
                storage = self.getDictStorage();
                if (emptyStorageProfile.profile(inliningTarget, storage == EmptyStorage.INSTANCE)) {
                    return self;
                }
                if (economicMapProfile.profile(inliningTarget, storage instanceof EconomicMapStorage)) {
                    removeNode.execute(frame, inliningTarget, (EconomicMapStorage) storage, key, hash);
                } else {
                    delItem.execute(frame, inliningTarget, storage, key, self);
                    return self;
                }
                // Equality can replace the set's storage. Retry the removal on the new storage.
            } while (storage != self.getDictStorage());
            return self;
        }
    }

    public abstract static class DiscardNode extends PythonBinaryBuiltinNode {

        public abstract boolean execute(VirtualFrame frame, PSet self, Object key);

        @Specialization
        boolean discard(VirtualFrame frame, PSet self, Object key,
                        @Bind Node inliningTarget,
                        @Cached BaseSetBuiltins.ConvertKeyNode conv,
                        @Cached HashingStorageDelItem delItem) {
            Object checkedKey = conv.execute(inliningTarget, key);
            return delItem.execute(frame, inliningTarget, self.getDictStorage(), checkedKey, self);
        }
    }
}
