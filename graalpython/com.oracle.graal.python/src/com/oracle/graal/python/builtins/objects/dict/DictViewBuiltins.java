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
package com.oracle.graal.python.builtins.objects.dict;

import static com.oracle.graal.python.nodes.SpecialMethodNames.J_ISDISJOINT;
import static com.oracle.graal.python.nodes.SpecialMethodNames.J___REVERSED__;

import java.util.List;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.annotations.Slot;
import com.oracle.graal.python.annotations.Slot.SlotKind;
import com.oracle.graal.python.builtins.CoreFunctions;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.PythonBuiltins;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PNotImplemented;
import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage;
import com.oracle.graal.python.builtins.objects.common.EmptyStorage;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetDictViewCollectionNode;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetItemNode;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetSetStorageForXorNode;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageAddAllToOther;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageCopy;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageDiff;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageForEach;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageForEachCallback;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetReverseIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKey;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKeyHash;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorValue;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageLen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageSetItem;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageTransferItem;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageXor;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap;
import com.oracle.graal.python.builtins.objects.common.PHashingCollection;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.dict.DictViewBuiltinsFactory.ContainedInNodeGen;
import com.oracle.graal.python.builtins.objects.dict.PDictView.PDictItemsView;
import com.oracle.graal.python.builtins.objects.dict.PDictView.PDictKeysView;
import com.oracle.graal.python.builtins.objects.set.PBaseSet;
import com.oracle.graal.python.builtins.objects.set.PSet;
import com.oracle.graal.python.builtins.objects.set.SetNodes;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotBinaryOp.BinaryOpBuiltinNode;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotLen.LenBuiltinNode;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotRichCompare;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotSqContains.SqContainsBuiltinNode;
import com.oracle.graal.python.lib.IteratorExhausted;
import com.oracle.graal.python.lib.PyIterNextNode;
import com.oracle.graal.python.lib.PyObjectGetIter;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.lib.PyObjectIsTrueNode;
import com.oracle.graal.python.lib.PyObjectRichCompareBool;
import com.oracle.graal.python.lib.PyObjectSizeNode;
import com.oracle.graal.python.lib.PySequenceContainsNode;
import com.oracle.graal.python.lib.PyTupleCheckNode;
import com.oracle.graal.python.lib.RichCmpOp;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.builtins.TupleNodes;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryBuiltinNode;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateNodeFactory;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.profiles.InlinedLoopConditionProfile;

@CoreFunctions(extendClasses = {PythonBuiltinClassType.PDictKeysView, PythonBuiltinClassType.PDictItemsView})
public final class DictViewBuiltins extends PythonBuiltins {
    public static final TpSlots SLOTS = DictViewBuiltinsSlotsGen.SLOTS;

    @Override
    protected List<? extends NodeFactory<? extends PythonBuiltinBaseNode>> getNodeFactories() {
        return DictViewBuiltinsFactory.getFactories();
    }

    @Builtin(name = "mapping", minNumOfPositionalArgs = 1, isGetter = true)
    @GenerateNodeFactory
    abstract static class MappingNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object mapping(PDictView self,
                        @Bind PythonLanguage language) {
            return PFactory.createMappingproxy(language, self.getWrappedDict());
        }
    }

    @Slot(SlotKind.sq_length)
    @GenerateUncached
    @GenerateNodeFactory
    public abstract static class LenNode extends LenBuiltinNode {
        @Specialization
        static int len(PDictView self,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageLen len) {
            return len.execute(inliningTarget, self.getWrappedStorage());
        }
    }

    @Slot(value = SlotKind.tp_iter, isComplex = true)
    @GenerateNodeFactory
    public abstract static class IterNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object getKeysViewIter(@SuppressWarnings("unused") PDictKeysView self,
                        @Bind Node inliningTarget,
                        @Shared("len") @Cached HashingStorageLen lenNode,
                        @Shared("getit") @Cached HashingStorageGetIterator getIterator,
                        @Bind PythonLanguage language) {
            HashingStorage storage = self.getWrappedStorage();
            return PFactory.createDictKeyIterator(language, self.getWrappedDict(), getIterator.execute(inliningTarget, storage), storage, lenNode.execute(inliningTarget, storage));
        }

        @Specialization
        static Object getItemsViewIter(PDictItemsView self,
                        @Bind Node inliningTarget,
                        @Shared("len") @Cached HashingStorageLen lenNode,
                        @Shared("getit") @Cached HashingStorageGetIterator getIterator,
                        @Bind PythonLanguage language) {
            HashingStorage storage = self.getWrappedStorage();
            return PFactory.createDictItemIterator(language, self.getWrappedDict(), getIterator.execute(inliningTarget, storage), storage, lenNode.execute(inliningTarget, storage));
        }
    }

    @Builtin(name = J___REVERSED__, minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class ReversedNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object getReversedKeysViewIter(PDictKeysView self,
                        @Bind Node inliningTarget,
                        @Shared @Cached HashingStorageLen lenNode,
                        @Shared @Cached HashingStorageGetReverseIterator getReverseIterator,
                        @Bind PythonLanguage language) {
            HashingStorage storage = self.getWrappedStorage();
            return PFactory.createDictReverseKeyIterator(language, self.getWrappedDict(), getReverseIterator.execute(inliningTarget, storage), storage, lenNode.execute(inliningTarget, storage));
        }

        @Specialization
        static Object getReversedItemsViewIter(PDictItemsView self,
                        @Bind Node inliningTarget,
                        @Shared @Cached HashingStorageLen lenNode,
                        @Shared @Cached HashingStorageGetReverseIterator getReverseIterator,
                        @Bind PythonLanguage language) {
            HashingStorage storage = self.getWrappedStorage();
            return PFactory.createDictReverseItemIterator(language, self.getWrappedDict(), getReverseIterator.execute(inliningTarget, storage), storage, lenNode.execute(inliningTarget, storage));
        }
    }

    @Slot(value = SlotKind.sq_contains, isComplex = true)
    @GenerateNodeFactory
    @ImportStatic(PGuards.class)
    public abstract static class ContainsNode extends SqContainsBuiltinNode {
        @SuppressWarnings("unused")
        @Specialization(guards = "len.execute(inliningTarget, self.getWrappedStorage()) == 0", limit = "1")
        static boolean containsEmpty(PDictView self, Object key,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageLen len) {
            return false;
        }

        @Specialization
        static boolean contains(VirtualFrame frame, PDictKeysView self, Object key,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached GetItemNode getItem) {
            return getItem.hasKey(frame, inliningTarget, self.getWrappedDict(), key);
        }

        @Specialization(guards = "tupleCheckNode.execute(inliningTarget, key)", limit = "1")
        static boolean contains(VirtualFrame frame, PDictItemsView self, Object key,
                        @Bind Node inliningTarget,
                        @SuppressWarnings("unused") @Exclusive @Cached PyTupleCheckNode tupleCheckNode,
                        @Exclusive @Cached GetItemNode getItem,
                        @Cached TupleNodes.GetTupleStorage getTupleStorage,
                        @Cached PyObjectRichCompareBool eqNode,
                        @Cached InlinedConditionProfile tupleLenProfile,
                        @Cached("createNotNormalized()") SequenceStorageNodes.GetItemNode getTupleItemNode) {
            SequenceStorage tupleStorage = getTupleStorage.execute(inliningTarget, key);
            if (tupleLenProfile.profile(inliningTarget, tupleStorage.length() != 2)) {
                return false;
            }
            Object value = getItem.execute(frame, inliningTarget, self.getWrappedDict(), getTupleItemNode.execute(tupleStorage, 0));
            if (value != null) {
                return eqNode.execute(frame, inliningTarget, value, getTupleItemNode.execute(tupleStorage, 1), RichCmpOp.Py_EQ);
            } else {
                return false;
            }
        }

        protected static boolean isFallback(Node inliningTarget, Object self, Object key, PyTupleCheckNode tupleCheckNode) {
            return !(self instanceof PDictView) || self instanceof PDictItemsView && !tupleCheckNode.execute(inliningTarget, key);
        }

        @SuppressWarnings("unused")
        @Specialization(guards = "isFallback(inliningTarget, self, key, tupleCheckNode)", limit = "1")
        static boolean contains(Object self, Object key,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached PyTupleCheckNode tupleCheckNode) {
            return false;
        }

    }

    @Builtin(name = J_ISDISJOINT, minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    public abstract static class IsDisjointNode extends PythonBinaryBuiltinNode {

        @Specialization(guards = {"self == other"})
        static boolean disjointSame(PDictView self, @SuppressWarnings("unused") PDictView other,
                        @Bind Node inliningTarget,
                        @Cached @Shared HashingStorageLen len) {
            return len.execute(inliningTarget, self.getWrappedStorage()) == 0;
        }

        @Specialization(guards = {"self != other"})
        static boolean disjointNotSame(VirtualFrame frame, PDictView self, PDictView other,
                        @Bind Node inliningTarget,
                        @Cached @Shared HashingStorageLen len,
                        @Cached @Shared InlinedConditionProfile sizeProfile,
                        @Cached @Shared PyObjectSizeNode sizeNode,
                        @Cached("create(false)") @Shared ContainedInNode contained) {
            return disjointImpl(frame, inliningTarget, self, other, len, sizeProfile, sizeNode, contained);
        }

        @Specialization
        static boolean disjoint(VirtualFrame frame, PDictView self, PBaseSet other,
                        @Bind Node inliningTarget,
                        @Cached @Shared HashingStorageLen len,
                        @Cached @Shared InlinedConditionProfile sizeProfile,
                        @Cached @Shared PyObjectSizeNode sizeNode,
                        @Cached("create(false)") @Shared ContainedInNode contained) {
            return disjointImpl(frame, inliningTarget, self, other, len, sizeProfile, sizeNode, contained);
        }

        private static boolean disjointImpl(VirtualFrame frame, Node inliningTarget, PDictView self, Object other, HashingStorageLen len, InlinedConditionProfile sizeProfile,
                        PyObjectSizeNode sizeNode, ContainedInNode contained) {
            if (sizeProfile.profile(inliningTarget, len.execute(inliningTarget, self.getWrappedStorage()) <= sizeNode.execute(frame, inliningTarget, other))) {
                return !contained.execute(frame, self, other);
            } else {
                return !contained.execute(frame, other, self);
            }
        }

        @Specialization(guards = {"!isAnySet(other)", "!isDictView(other)"})
        static boolean disjoint(VirtualFrame frame, PDictView self, Object other,
                        @Cached("create(false)") @Shared ContainedInNode contained) {
            return !contained.execute(frame, other, self);
        }
    }

    /**
     * See CPython's dictobject.c all_contained_in and dictviews_isdisjoint. The semantics of dict
     * view comparisons dictates that we need to use iteration to compare them in the general case.
     */
    protected abstract static class ContainedInNode extends PNodeWithContext {
        private final boolean checkAll;

        public ContainedInNode(boolean checkAll) {
            this.checkAll = checkAll;
        }

        public abstract boolean execute(VirtualFrame frame, Object self, Object other);

        @Specialization
        public boolean doIt(VirtualFrame frame, Object self, Object other,
                        @Bind Node inliningTarget,
                        @Cached InlinedLoopConditionProfile loopConditionProfile,
                        @Cached PyObjectGetIter getIterNode,
                        @Cached PyIterNextNode nextNode,
                        @Cached PySequenceContainsNode containsNode,
                        @Cached PyObjectIsTrueNode isTrueNode) {
            Object iterator = getIterNode.execute(frame, inliningTarget, self);
            boolean ok = checkAll;
            int loopCount = 0;
            try {
                while (loopConditionProfile.profile(inliningTarget, checkAll && ok || !checkAll && !ok)) {
                    Object item;
                    try {
                        item = nextNode.execute(frame, inliningTarget, iterator);
                    } catch (IteratorExhausted e) {
                        break;
                    }
                    ok = isTrueNode.execute(frame, containsNode.execute(frame, inliningTarget, other, item));
                    if (CompilerDirectives.hasNextTier() && loopCount < Integer.MAX_VALUE) {
                        loopCount++;
                    }
                }
            } finally {
                LoopNode.reportLoopCount(this, loopCount);
            }
            return ok;
        }

        @NeverDefault
        static ContainedInNode create() {
            return ContainedInNodeGen.create(true);
        }

        @NeverDefault
        static ContainedInNode create(boolean all) {
            return ContainedInNodeGen.create(all);
        }
    }

    @Slot(value = SlotKind.tp_richcompare, isComplex = true)
    @GenerateNodeFactory
    abstract static class DictViewRichcompareHelperNode extends TpSlotRichCompare.RichCmpBuiltinNode {

        protected static boolean reverse(RichCmpOp op) {
            return op == RichCmpOp.Py_GE || op == RichCmpOp.Py_GT;
        }

        static boolean isDictViewOrSet(Object o) {
            return o instanceof PDictView || o instanceof PBaseSet;
        }

        @Specialization(guards = "isDictViewOrSet(other)")
        static boolean doIt(VirtualFrame frame, PDictView self, Object other, RichCmpOp originalOp,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile isSetProfile,
                        @Cached InlinedConditionProfile lenCheckProfile,
                        @Cached InlinedConditionProfile reverseProfile,
                        @Cached HashingStorageLen selfLenNode,
                        @Cached HashingStorageLen otherLenNode,
                        @Cached ContainedInNode allContained) {
            // Note: more compact (to help hosted inlining) implementation, but should be in the end
            // the same as CPython dictview_richcompare
            RichCmpOp op = originalOp != RichCmpOp.Py_NE ? originalOp : RichCmpOp.Py_EQ;

            int lenSelf = selfLenNode.execute(inliningTarget, self.getWrappedStorage());
            HashingStorage otherStorage;
            if (isSetProfile.profile(inliningTarget, other instanceof PBaseSet)) {
                otherStorage = ((PBaseSet) other).getDictStorage();
            } else {
                otherStorage = ((PDictView) other).getWrappedStorage();
            }

            int lenOther = otherLenNode.execute(inliningTarget, otherStorage);
            if (lenCheckProfile.profile(inliningTarget, !op.compareResultToBool(lenSelf - lenOther))) {
                return originalOp == RichCmpOp.Py_NE;
            }
            Object left = self;
            Object right = other;
            if (reverseProfile.profile(inliningTarget, reverse(op))) {
                left = other;
                right = self;
            }
            boolean result = allContained.execute(frame, left, right);
            if (originalOp == RichCmpOp.Py_NE) {
                result = !result;
            }
            return result;
        }

        @Fallback
        @SuppressWarnings("unused")
        static PNotImplemented wrongTypes(Object self, Object other, RichCmpOp op) {
            return PNotImplemented.NOT_IMPLEMENTED;
        }
    }

    @Slot(value = SlotKind.nb_subtract, isComplex = true)
    @GenerateNodeFactory
    abstract static class SubNode extends BinaryOpBuiltinNode {

        @Specialization
        static PBaseSet doKeysView(VirtualFrame frame, PDictKeysView self, PBaseSet other,
                        @Bind Node inliningTarget,
                        @Shared("diff") @Cached HashingStorageDiff diffNode,
                        @Shared @Cached HashingStorageCopy copy,
                        @Bind PythonLanguage language) {
            HashingStorage storage = diffNode.executeWithFixedStorage(frame, inliningTarget, copy.execute(inliningTarget, self.getWrappedStorage()), other);
            return PFactory.createSet(language, storage);
        }

        @Specialization
        static PBaseSet doKeysView(VirtualFrame frame, PDictKeysView self, PDictKeysView other,
                        @Bind Node inliningTarget,
                        @Cached GetDictViewCollectionNode getCollection,
                        @Exclusive @Cached HashingStorageDiff diffNode,
                        @Exclusive @Cached HashingStorageCopy copy,
                        @Bind PythonLanguage language) {
            HashingStorage storage = diffNode.executeWithFixedStorage(frame, inliningTarget, copy.execute(inliningTarget, self.getWrappedStorage()), getCollection.execute(inliningTarget, other));
            return PFactory.createSet(language, storage);
        }

        @Specialization
        static PBaseSet doKeysView(VirtualFrame frame, PDictKeysView self, Object other,
                        @Bind Node inliningTarget,
                        @Shared("constrSet") @Cached SetNodes.ConstructSetNode constructSetNode,
                        @Shared("diff") @Cached HashingStorageDiff diffNode,
                        @Shared @Cached HashingStorageCopy copy,
                        @Bind PythonLanguage language) {
            HashingStorage left = copy.execute(inliningTarget, self.getWrappedStorage());
            PSet right = constructSetNode.execute(frame, other);
            HashingStorage storage = diffNode.executeWithFixedStorage(frame, inliningTarget, left, right);
            return PFactory.createSet(language, storage);
        }

        @Specialization
        static PBaseSet doItemsView(VirtualFrame frame, PDictItemsView self, PBaseSet other,
                        @Bind Node inliningTarget,
                        @Shared("constrSet") @Cached SetNodes.ConstructSetNode constructSetNode,
                        @Shared("diff") @Cached HashingStorageDiff diffNode,
                        @Bind PythonLanguage language) {
            PSet selfSet = constructSetNode.execute(frame, self);
            HashingStorage storage = diffNode.executeWithFixedStorage(frame, inliningTarget, selfSet.getDictStorage(), other);
            return PFactory.createSet(language, storage);
        }

        @Fallback
        static PBaseSet doGeneric(VirtualFrame frame, Object self, Object other,
                        @Bind Node inliningTarget,
                        @Shared("constrSet") @Cached SetNodes.ConstructSetNode constructSetNode,
                        @Shared("diff") @Cached HashingStorageDiff diffNode,
                        @Bind PythonLanguage language) {
            HashingStorage left = constructSetNode.execute(frame, self).getDictStorage();
            PSet right = constructSetNode.execute(frame, other);
            HashingStorage storage = diffNode.executeWithFixedStorage(frame, inliningTarget, left, right);
            return PFactory.createSet(language, storage);
        }
    }

    @GenerateInline
    @GenerateCached(false)
    abstract static class GetCopiedStorageForBinopNode extends Node {
        public abstract HashingStorage execute(Frame frame, Node inliningTarget, Object obj);

        @Specialization
        static HashingStorage doView(Node inliningTarget, PDictKeysView obj,
                        @Shared @Cached HashingStorageCopy copyNode) {
            return copyNode.execute(inliningTarget, obj.getWrappedStorage());
        }

        @Specialization
        static HashingStorage doSet(Node inliningTarget, PBaseSet obj,
                        @Shared @Cached HashingStorageCopy copyNode) {
            return copyNode.execute(inliningTarget, obj.getDictStorage());
        }

        @Fallback
        static HashingStorage doOther(VirtualFrame frame, Object obj,
                        @Cached SetNodes.ConstructSetNode constructSetNode) {
            return constructSetNode.execute(frame, obj).getDictStorage();
        }
    }

    @Slot(value = SlotKind.nb_and, isComplex = true)
    @GenerateNodeFactory
    abstract static class AndNode extends BinaryOpBuiltinNode {

        @Specialization
        static Object intersect(VirtualFrame frame, Object left, Object right,
                        @Bind Node inliningTarget,
                        @Bind PythonLanguage language,
                        @Cached HashingStorageLen lenNode,
                        @Cached InlinedConditionProfile searchSetProfile,
                        @Cached PyObjectHashNode hashNode,
                        @Cached HashingCollectionNodes.GetItemWithHashNode lookup,
                        @Cached HashingCollectionNodes.SetItemWithHashNode addWithHash,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode next,
                        @Cached PySequenceContainsNode contains,
                        @Cached HashingCollectionNodes.SetItemNode add) {
            Object view = left instanceof PDictKeysView || left instanceof PDictItemsView ? left : right;
            Object other = view == left ? right : left;
            if (!(view instanceof PDictView dictView)) {
                return PNotImplemented.NOT_IMPLEMENTED;
            }
            PSet exactSet = other instanceof PSet set && PGuards.isBuiltinSet(set) ? set : null;
            int size = lenNode.execute(inliningTarget, dictView.getWrappedStorage());
            Object toIterate = other;
            Object toSearch = view;
            boolean searchSet = exactSet != null && size <= lenNode.execute(inliningTarget, exactSet.getDictStorage());
            boolean searchLargerView = (other instanceof PDictKeysView || other instanceof PDictItemsView) &&
                            size < lenNode.execute(inliningTarget, ((PDictView) other).getWrappedStorage());
            if (searchSet || searchLargerView) {
                toIterate = view;
                toSearch = other;
            }
            PSet result = PFactory.createSet(language);
            Object iterator = getIter.execute(frame, inliningTarget, toIterate);
            int count = 0;
            while (true) {
                Object key;
                try {
                    key = next.execute(frame, inliningTarget, iterator);
                } catch (IteratorExhausted done) {
                    break;
                }
                if (searchSetProfile.profile(inliningTarget, searchSet)) {
                    // set.intersection(view) hashes once per key and stops when the set is covered.
                    long hash = hashNode.execute(frame, inliningTarget, key);
                    if (lookup.execute(frame, inliningTarget, exactSet, key, hash) != null) {
                        addWithHash.execute(frame, inliningTarget, result, key, hash, PNone.NONE);
                        if (lenNode.execute(inliningTarget, result.getDictStorage()) >= lenNode.execute(inliningTarget, exactSet.getDictStorage())) {
                            break;
                        }
                    }
                } else if (contains.execute(frame, inliningTarget, toSearch, key)) {
                    add.execute(frame, inliningTarget, result, key, PNone.NONE);
                }
                if (CompilerDirectives.hasNextTier() && count < Integer.MAX_VALUE) {
                    count++;
                }
            }
            LoopNode.reportLoopCount(inliningTarget, count);
            return result;
        }
    }

    @Slot(value = SlotKind.nb_or, isComplex = true)
    @GenerateNodeFactory
    public abstract static class OrNode extends BinaryOpBuiltinNode {

        @Specialization
        static PBaseSet doGeneric(VirtualFrame frame, Object self, Object other,
                        @Bind Node inliningTarget,
                        @Cached GetCopiedStorageForBinopNode getStorage,
                        @Cached HashingStorageAddAllToOther addAllToOther,
                        @Bind PythonLanguage language) {
            HashingStorage left = getStorage.execute(frame, inliningTarget, self);
            HashingStorage right = getStorage.execute(frame, inliningTarget, other);
            return PFactory.createSet(language, addAllToOther.executeWithFixedStorage(frame, inliningTarget, left, right));
        }
    }

    static final class DictItemsXorState {
        final PythonLanguage language;
        final EconomicMapStorage remaining;
        HashingStorage resultStorage = EmptyStorage.INSTANCE;

        DictItemsXorState(PythonLanguage language, EconomicMapStorage remaining) {
            this.language = language;
            this.remaining = remaining;
        }
    }

    @GenerateInline
    @GenerateCached(false)
    abstract static class CopyToEconomicMapNode extends Node {
        abstract EconomicMapStorage execute(Frame frame, Node inliningTarget, HashingStorage storage);

        @Specialization
        static EconomicMapStorage doEconomic(Node inliningTarget, EconomicMapStorage storage,
                        @Cached HashingStorageCopy copyNode) {
            return (EconomicMapStorage) copyNode.execute(inliningTarget, storage);
        }

        @Fallback
        static EconomicMapStorage doGeneric(Frame frame, Node inliningTarget, HashingStorage storage,
                        @Cached HashingStorageForEach forEach,
                        @Cached HashingStorageTransferItem transferItem) {
            EconomicMapStorage result = EconomicMapStorage.createWithSideEffects();
            return (EconomicMapStorage) forEach.executeWithFixedStorage(frame, inliningTarget, storage, transferItem, result);
        }
    }

    @GenerateInline
    @GenerateCached(false)
    public abstract static class DictItemsXorCallback extends HashingStorageForEachCallback<DictItemsXorState> {
        @Override
        public abstract DictItemsXorState execute(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, DictItemsXorState state);

        @Specialization
        static DictItemsXorState doGeneric(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, DictItemsXorState state,
                        @Cached ObjectHashMap.GetNode getItem,
                        @Cached ObjectHashMap.RemoveNode removeNode,
                        @Cached PyObjectRichCompareBool eqNode,
                        @Cached HashingStorageSetItem setItem,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorValue iterValue,
                        @Cached HashingStorageIteratorKeyHash iterHash) {
            Object key = iterKey.execute(inliningTarget, storage, it);
            long hash = iterHash.execute(frame, inliningTarget, storage, it);
            Object rightValue = iterValue.execute(inliningTarget, storage, it);
            Object leftValue = getItem.executeAssumingStableStorage(frame, inliningTarget, state.remaining, key, hash);
            boolean delete = leftValue != null && eqNode.execute(frame, inliningTarget, leftValue, rightValue, RichCmpOp.Py_EQ);
            if (delete) {
                removeNode.executeAssumingStableStorage(frame, inliningTarget, state.remaining, key, hash);
            } else {
                PTuple pair = PFactory.createTuple(state.language, new Object[]{key, rightValue});
                state.resultStorage = setItem.execute(frame, inliningTarget, state.resultStorage, pair, PNone.NONE);
            }
            return state;
        }
    }

    @GenerateInline
    @GenerateCached(false)
    public abstract static class AddDictItemsToSetCallback extends HashingStorageForEachCallback<HashingStorage> {
        @Override
        public abstract HashingStorage execute(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, HashingStorage resultStorage);

        @Specialization
        static HashingStorage doGeneric(Frame frame, Node inliningTarget, HashingStorage storage, HashingStorageIterator it, HashingStorage resultStorage,
                        @Bind PythonLanguage language,
                        @Cached HashingStorageSetItem setItem,
                        @Cached HashingStorageIteratorKey iterKey,
                        @Cached HashingStorageIteratorValue iterValue) {
            PTuple pair = PFactory.createTuple(language, new Object[]{iterKey.execute(inliningTarget, storage, it), iterValue.execute(inliningTarget, storage, it)});
            return setItem.execute(frame, inliningTarget, resultStorage, pair, PNone.NONE);
        }
    }

    @Slot(value = SlotKind.nb_xor, isComplex = true)
    @GenerateNodeFactory
    @ImportStatic(PGuards.class)
    public abstract static class XorNode extends BinaryOpBuiltinNode {

        @Specialization
        static PBaseSet doItemsViews(VirtualFrame frame, PDictItemsView self, PDictItemsView other,
                        @Bind Node inliningTarget,
                        @Cached CopyToEconomicMapNode copyToEconomicMapNode,
                        @Cached HashingStorageForEach forEachRight,
                        @Cached HashingStorageForEach forEachRemaining,
                        @Cached DictItemsXorCallback xorCallback,
                        @Cached AddDictItemsToSetCallback addRemainingCallback,
                        @Bind PythonLanguage language) {
            // CPython has a dedicated dictitems_xor helper: copy the left dict, iterate the right
            // dict by key/hash, compare values for matching keys, and emit item tuples.
            EconomicMapStorage remaining = copyToEconomicMapNode.execute(frame, inliningTarget, self.getWrappedStorage());
            DictItemsXorState state = new DictItemsXorState(language, remaining);
            Object wrapped = other.getWrappedDict();
            PHashingCollection owner = wrapped instanceof PHashingCollection collection ? collection : null;
            forEachRight.execute(frame, inliningTarget, other.getWrappedStorage(), owner, xorCallback, state);
            HashingStorage result = forEachRemaining.executeWithFixedStorage(frame, inliningTarget, remaining, addRemainingCallback, state.resultStorage);
            return PFactory.createSet(language, result);
        }

        @Specialization(guards = "isDictKeysView(self) || isAnySet(self)")
        static PBaseSet doKeysViewOrSet(VirtualFrame frame, Object self, Object other,
                        @Bind Node inliningTarget,
                        @Shared @Cached GetSetStorageForXorNode getRightStorage,
                        @Shared @Cached HashingStorageXor xor,
                        @Bind PythonLanguage language) {
            HashingStorage left = getKeysViewOrSetStorage(self);
            HashingStorage right = getRightStorage.execute(frame, inliningTarget, other);
            Object wrapped = self instanceof PDictKeysView view ? view.getWrappedDict() : self;
            PHashingCollection leftOwner = wrapped instanceof PHashingCollection owner ? owner : null;
            PHashingCollection rightOwner = other instanceof PHashingCollection owner ? owner : null;
            return PFactory.createSet(language, xor.executePreservingLeft(frame, inliningTarget, left, leftOwner, right, rightOwner));
        }

        private static HashingStorage getKeysViewOrSetStorage(Object self) {
            if (self instanceof PDictKeysView keysView) {
                return keysView.getWrappedStorage();
            }
            return ((PBaseSet) self).getDictStorage();
        }

        @Fallback
        static PBaseSet doGeneric(VirtualFrame frame, Object self, Object other,
                        @Bind Node inliningTarget,
                        @Cached SetNodes.ConstructSetNode constructSetNode,
                        @Shared @Cached GetSetStorageForXorNode getRightStorage,
                        @Shared @Cached HashingStorageXor xor,
                        @Bind PythonLanguage language) {
            HashingStorage left = constructSetNode.execute(frame, self).getDictStorage();
            HashingStorage right = getRightStorage.execute(frame, inliningTarget, other);
            return PFactory.createSet(language, xor.executeWithPrivateLeft(frame, inliningTarget, left, right, other instanceof PHashingCollection owner ? owner : null));
        }
    }
}
