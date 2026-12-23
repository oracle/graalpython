/*
 * Copyright (c) 2017, 2026, Oracle and/or its affiliates.
 * Copyright (c) 2014, Regents of the University of California
 *
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without modification, are
 * permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this list of
 * conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice, this list of
 * conditions and the following disclaimer in the documentation and/or other materials provided
 * with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS
 * OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF
 * MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE
 * COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE
 * GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED
 * AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED
 * OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.oracle.graal.python.builtins.objects.set;

import static com.oracle.graal.python.nodes.BuiltinNames.J_ADD;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SET;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.TypeError;

import java.util.List;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.annotations.HashNotImplemented;
import com.oracle.graal.python.annotations.Slot;
import com.oracle.graal.python.annotations.Slot.SlotKind;
import com.oracle.graal.python.annotations.Slot.SlotSignature;
import com.oracle.graal.python.builtins.CoreFunctions;
import com.oracle.graal.python.builtins.Python3Core;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.PythonBuiltins;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PNotImplemented;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetSetLookupOperandNode;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetSetStorageForXorNode;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageAddAllToCollection;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageClear;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageCopy;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageDiff;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKey;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorNext;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageLen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStoragePop;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageXor;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageXorIntoCollection;
import com.oracle.graal.python.builtins.objects.common.PHashingCollection;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.dict.PDictView;
import com.oracle.graal.python.builtins.objects.mappingproxy.PMappingproxy;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.lib.IteratorExhausted;
import com.oracle.graal.python.lib.PyIterNextNode;
import com.oracle.graal.python.lib.PyObjectGetIter;
import com.oracle.graal.python.lib.PySetDiscard;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.SpecialMethodNames;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryBuiltinNode;
import com.oracle.graal.python.nodes.object.GetClassNode.GetPythonObjectClassNode;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.exception.PythonErrorType;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.PSequence;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateNodeFactory;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Idempotent;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;

/**
 * binary operations are implemented in {@link BaseSetBuiltins}
 */
@CoreFunctions(extendClasses = PythonBuiltinClassType.PSet)
@HashNotImplemented
public final class SetBuiltins extends PythonBuiltins {
    public static final TpSlots SLOTS = SetBuiltinsSlotsGen.SLOTS;

    @Override
    public void initialize(Python3Core core) {
        super.initialize(core);
    }

    @Override
    protected List<? extends NodeFactory<? extends PythonBuiltinBaseNode>> getNodeFactories() {
        return SetBuiltinsFactory.getFactories();
    }

    // set([iterable])
    @Slot(value = SlotKind.tp_new, isComplex = true)
    @SlotSignature(name = J_SET, minNumOfPositionalArgs = 1, takesVarArgs = true, takesVarKeywordArgs = true)
    @GenerateNodeFactory
    public abstract static class SetNode extends PythonBuiltinNode {
        @Specialization(guards = "isBuiltinSet(cls)")
        public PSet setEmpty(@SuppressWarnings("unused") Object cls, @SuppressWarnings("unused") Object arg,
                        @Bind PythonLanguage language) {
            return PFactory.createSet(language);
        }

        @Fallback
        public PSet setEmpty(Object cls, @SuppressWarnings("unused") Object arg,
                        @Cached TypeNodes.GetInstanceShape getInstanceShape) {
            return PFactory.createSet(cls, getInstanceShape.execute(cls));
        }

        protected static boolean isBuiltinSet(Object cls) {
            return cls == PythonBuiltinClassType.PSet;
        }
    }

    @Slot(value = SlotKind.tp_init, isComplex = true)
    @SlotSignature(name = "set", minNumOfPositionalArgs = 1, maxNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    @ImportStatic(PGuards.class)
    public abstract static class InitNode extends PythonBuiltinNode {

        @Specialization(guards = "isNoValue(iterable)")
        static PNone doNoValue(PSet self, @SuppressWarnings("unused") PNone iterable,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageClear clearNode) {
            HashingStorage newStorage = clearNode.execute(inliningTarget, self.getDictStorage());
            self.setDictStorage(newStorage);
            return PNone.NONE;
        }

        @Specialization(guards = {"!isNoValue(iterable)"})
        static PNone doGeneric(VirtualFrame frame, PSet self, Object iterable,
                        @Bind Node inliningTarget,
                        @Cached HashingCollectionNodes.GetClonedHashingStorageNode getHashingStorageNode) {
            HashingStorage storage = getHashingStorageNode.getForSets(frame, inliningTarget, iterable);
            self.setDictStorage(storage);
            return PNone.NONE;
        }

        @Fallback
        static PNone fail(@SuppressWarnings("unused") VirtualFrame frame, @SuppressWarnings("unused") Object self, Object iterable,
                        @Bind Node inliningTarget) {
            throw PRaiseNode.raiseStatic(inliningTarget, TypeError, ErrorMessages.SET_DOES_NOT_SUPPORT_ITERABLE_OBJ, iterable);
        }
    }

    @Builtin(name = "copy", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class CopyNode extends PythonBuiltinNode {

        @Specialization
        static PSet doSet(PSet self,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageCopy copyNode,
                        @Bind PythonLanguage language) {
            return PFactory.createSet(language, copyNode.execute(inliningTarget, self.getDictStorage()));
        }
    }

    @Builtin(name = "clear", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class ClearNode extends PythonUnaryBuiltinNode {

        @Specialization
        public static Object clear(PSet self,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageClear clearNode) {
            HashingStorage newStorage = clearNode.execute(inliningTarget, self.getDictStorage());
            self.setDictStorage(newStorage);
            return PNone.NONE;
        }
    }

    @Builtin(name = J_ADD, minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    public abstract static class AddNode extends PythonBinaryBuiltinNode {

        @Specialization
        public static Object add(VirtualFrame frame, PSet self, Object o,
                        @Cached SetNodes.AddNode addNode) {
            addNode.execute(frame, self, o);
            return PNone.NONE;
        }
    }

    @Slot(value = SlotKind.nb_inplace_or, isComplex = true)
    @GenerateNodeFactory
    public abstract static class IOrNode extends PythonBinaryBuiltinNode {
        @Specialization
        static Object doSet(VirtualFrame frame, PSet self, PBaseSet other,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageAddAllToCollection addAllToOther) {
            addAllToOther.execute(frame, inliningTarget, other.getDictStorage(), other, self);
            return self;
        }

        @SuppressWarnings("unused")
        @Fallback
        Object doOr(Object self, Object other) {
            return PNotImplemented.NOT_IMPLEMENTED;
        }
    }

    @Builtin(name = "union", minNumOfPositionalArgs = 1, takesVarArgs = true)
    @GenerateNodeFactory
    abstract static class UnionNode extends PythonBuiltinNode {

        @Specialization(guards = {"args.length == len", "args.length < 32"}, limit = "3")
        static PBaseSet doCached(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Cached("args.length") int len,
                        @Shared @Cached HashingStorageCopy copyNode,
                        @Shared @Cached UpdateSingleNode update,
                        @Bind PythonLanguage language) {
            PSet result = PFactory.createSet(language, copyNode.execute(inliningTarget, self.getDictStorage()));
            for (int i = 0; i < len; i++) {
                update.execute(frame, result, args[i]);
            }
            return result;
        }

        @Specialization(replaces = "doCached")
        static PBaseSet doGeneric(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Shared @Cached HashingStorageCopy copyNode,
                        @Shared @Cached UpdateSingleNode update,
                        @Bind PythonLanguage language) {
            PSet result = PFactory.createSet(language, copyNode.execute(inliningTarget, self.getDictStorage()));
            for (int i = 0; i < args.length; i++) {
                update.execute(frame, result, args[i]);
            }
            LoopNode.reportLoopCount(inliningTarget, args.length);
            return result;
        }
    }

    @ImportStatic({PGuards.class, PythonOptions.class})
    @GenerateUncached
    @GenerateInline(false)       // footprint reduction 108 -> 90
    public abstract static class UpdateSingleNode extends Node {

        public abstract void execute(VirtualFrame frame, PHashingCollection collection, Object other);

        @Specialization
        static void update(VirtualFrame frame, PHashingCollection collection, PHashingCollection other,
                        @Bind Node inliningTarget,
                        @Shared("addAll") @Cached HashingStorageAddAllToCollection addAllToOther) {
            HashingStorage dictStorage = other.getDictStorage();
            addAllToOther.execute(frame, inliningTarget, dictStorage, other, collection);
        }

        @Idempotent
        static boolean hasManagedDict(PDictView.PDictKeysView view) {
            return view.getWrappedDict() instanceof PHashingCollection;
        }

        @Specialization(guards = "!hasManagedDict(other)")
        static void update(VirtualFrame frame, PHashingCollection collection, PDictView.PDictKeysView other,
                        @Bind Node inliningTarget,
                        @Shared("addAll") @Cached HashingStorageAddAllToCollection addAllToOther) {
            HashingStorage dictStorage = other.getWrappedStorage();
            addAllToOther.executeWithFixedStorage(frame, inliningTarget, dictStorage, collection);
        }

        @Idempotent
        static boolean isBuiltinDictMappingproxy(Object other) {
            return other instanceof PMappingproxy proxy && proxy.getMapping() instanceof PDict dict && PGuards.isBuiltinDict(dict);
        }

        @Idempotent
        static boolean isManagedDictKeysView(Object other) {
            return other instanceof PDictView.PDictKeysView view && hasManagedDict(view);
        }

        @Specialization(guards = "isBuiltinDictMappingproxy(other) || isManagedDictKeysView(other)")
        static void updateDictKeys(VirtualFrame frame, PHashingCollection collection, Object other,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageGetIterator getStorageIter,
                        @Cached HashingStorageIteratorNext storageIterNext,
                        @Cached HashingStorageIteratorKey storageIterKey,
                        @Cached HashingStorageLen lenNode,
                        @Exclusive @Cached HashingCollectionNodes.SetItemNode setStorageItem,
                        @Exclusive @Cached InlinedBranchProfile storageChanged,
                        @Exclusive @Cached InlinedBranchProfile mutationDetected,
                        @Cached PRaiseNode raiseNode) {
            PHashingCollection dict = (PHashingCollection) (other instanceof PDictView.PDictKeysView view ? view.getWrappedDict() : ((PMappingproxy) other).getMapping());
            HashingStorage source = dict.getDictStorage();
            HashingStorageIterator iterator = getStorageIter.execute(inliningTarget, source);
            int size = lenNode.execute(inliningTarget, source);
            int seen = 0;
            // Avoid Python iterator dispatch, but preserve its size checks and hashing behavior.
            // Iterating a dict view or proxy still calls user-defined __hash__ methods, which may
            // mutate the source.
            while (true) {
                HashingStorage current = dict.getDictStorage();
                if (lenNode.execute(inliningTarget, current) != size) {
                    mutationDetected.enter(inliningTarget);
                    throw raiseNode.raise(inliningTarget, PythonErrorType.RuntimeError, ErrorMessages.CHANGED_SIZE_DURING_ITERATION, "dictionary");
                }
                if (current != source) {
                    storageChanged.enter(inliningTarget);
                    iterator.checkStorageTransition(source, current);
                    source = current;
                }
                if (!storageIterNext.execute(inliningTarget, source, iterator)) {
                    break;
                }
                if (seen == size) {
                    mutationDetected.enter(inliningTarget);
                    throw raiseNode.raise(inliningTarget, PythonErrorType.RuntimeError, ErrorMessages.DICTIONARY_KEYS_CHANGED_DURING_ITERATION);
                }
                seen++;
                Object key = storageIterKey.execute(inliningTarget, source, iterator);
                setStorageItem.execute(frame, inliningTarget, collection, key, PNone.NONE);
            }
            LoopNode.reportLoopCount(inliningTarget, seen);
        }

        @Idempotent
        static boolean isBuiltinSequence(Node inliningTarget, Object other, GetPythonObjectClassNode getClassNode) {
            return other instanceof PSequence && getClassNode.execute(inliningTarget, (PSequence) other) instanceof PythonBuiltinClassType;
        }

        @Specialization(guards = "isBuiltinSequence(inliningTarget, other, getClassNode)", limit = "1")
        static void doBuiltin(VirtualFrame frame, PHashingCollection collection, @SuppressWarnings("unused") PSequence other,
                        @Bind Node inliningTarget,
                        @SuppressWarnings("unused") @Exclusive @Cached GetPythonObjectClassNode getClassNode,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItemScalarNode,
                        @Exclusive @Cached HashingCollectionNodes.SetItemNode setStorageItem) {
            int i = 0;
            while (true) {
                // Hashing or comparing a key can resize the source list or replace its storage.
                SequenceStorage sequenceStorage = getSequenceStorageNode.execute(inliningTarget, other);
                if (i >= sequenceStorage.length()) {
                    break;
                }
                Object key = getItemScalarNode.execute(inliningTarget, sequenceStorage, i);
                setStorageItem.execute(frame, inliningTarget, collection, key, PNone.NONE);
                i++;
            }
            LoopNode.reportLoopCount(inliningTarget, i);
        }

        @Specialization(guards = {"!isPHashingCollection(other)", "!isDictKeysView(other)", "!isBuiltinDictMappingproxy(other)",
                        "!isBuiltinSequence(inliningTarget, other, getClassNode)"}, limit = "1")
        static void doIterable(VirtualFrame frame, PHashingCollection collection, Object other,
                        @Bind Node inliningTarget,
                        @SuppressWarnings("unused") @Exclusive @Cached GetPythonObjectClassNode getClassNode,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode nextNode,
                        @Exclusive @Cached HashingCollectionNodes.SetItemNode setStorageItem) {
            Object iterator = getIter.execute(frame, inliningTarget, other);
            while (true) {
                Object key;
                try {
                    key = nextNode.execute(frame, inliningTarget, iterator);
                } catch (IteratorExhausted e) {
                    return;
                }
                setStorageItem.execute(frame, inliningTarget, collection, key, PNone.NONE);
            }
        }

        @NeverDefault
        public static UpdateSingleNode create() {
            return SetBuiltinsFactory.UpdateSingleNodeGen.create();
        }

        public static UpdateSingleNode getUncached() {
            return SetBuiltinsFactory.UpdateSingleNodeGen.getUncached();
        }
    }

    @Builtin(name = "update", minNumOfPositionalArgs = 1, takesVarArgs = true)
    @GenerateNodeFactory
    public abstract static class UpdateNode extends PythonBuiltinNode {

        @Specialization(guards = "isNoValue(other)")
        @SuppressWarnings("unused")
        static PNone doSet(VirtualFrame frame, PSet self, PNone other) {
            return PNone.NONE;
        }

        @Specialization(guards = "args.length == 1")
        static PNone doCached(VirtualFrame frame, PSet self, Object[] args,
                        @Shared @Cached UpdateSingleNode update) {
            update.execute(frame, self, args[0]);
            return PNone.NONE;
        }

        @Specialization(guards = {"args.length == len", "args.length < 32"}, limit = "3")
        static PNone doCached(VirtualFrame frame, PSet self, Object[] args,
                        @Cached("args.length") int len,
                        @Shared @Cached UpdateSingleNode update) {
            for (int i = 0; i < len; i++) {
                update.execute(frame, self, args[i]);
            }
            return PNone.NONE;
        }

        @Specialization(replaces = "doCached")
        static PNone doSet(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Shared @Cached UpdateSingleNode update) {
            for (Object o : args) {
                update.execute(frame, self, o);
            }
            LoopNode.reportLoopCount(inliningTarget, args.length);
            return PNone.NONE;
        }

        static boolean isOther(Object arg) {
            return !(PGuards.isNoValue(arg) || arg instanceof Object[]);
        }

        @Specialization(guards = "isOther(other)")
        static PNone doSet(VirtualFrame frame, PSet self, Object other,
                        @Shared @Cached UpdateSingleNode update) {
            update.execute(frame, self, other);
            return PNone.NONE;
        }
    }

    @Slot(value = SlotKind.nb_inplace_and, isComplex = true)
    @GenerateNodeFactory
    public abstract static class IAndNode extends PythonBinaryBuiltinNode {

        @Specialization
        static PBaseSet doPBaseSet(VirtualFrame frame, PSet left, PBaseSet right,
                        @Bind Node inliningTarget,
                        @Cached SetNodes.IntersectSmallerStorageNode intersectNode) {
            HashingStorage storage = intersectNode.execute(frame, inliningTarget, right, left);
            left.setDictStorage(storage);
            return left;
        }

        @SuppressWarnings("unused")
        @Fallback
        Object doAnd(Object self, Object other) {
            return PNotImplemented.NOT_IMPLEMENTED;
        }
    }

    @Builtin(name = "intersection", minNumOfPositionalArgs = 1, takesVarArgs = true)
    @GenerateNodeFactory
    public abstract static class IntersectNode extends PythonBuiltinNode {

        @Specialization(guards = "isNoValue(other)")
        Object doSet(@SuppressWarnings("unused") VirtualFrame frame, PSet self, @SuppressWarnings("unused") PNone other,
                        @Bind Node inliningTarget,
                        @Shared @Cached HashingStorageCopy copyNode) {
            HashingStorage result = copyNode.execute(inliningTarget, self.getDictStorage());
            return createResult(self, result);
        }

        @Specialization(guards = {"args.length == len", "args.length < 32"}, limit = "3")
        Object doCached(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Cached("args.length") int len,
                        @Shared @Cached HashingStorageCopy copyNode,
                        @Shared @Cached SetNodes.IntersectOperandNode intersectNode,
                        @Shared @Cached InlinedConditionProfile noArgsProfile,
                        @Shared @Cached InlinedBranchProfile multipleArgsProfile) {
            HashingStorage result = intersectNode.executeMultiple(frame, inliningTarget, self, args, len, PythonLanguage.get(inliningTarget), copyNode, noArgsProfile, multipleArgsProfile);
            return createResult(self, result);
        }

        @Specialization(replaces = "doCached")
        Object doGeneric(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Shared @Cached HashingStorageCopy copyNode,
                        @Shared @Cached SetNodes.IntersectOperandNode intersectNode,
                        @Shared @Cached InlinedConditionProfile noArgsProfile,
                        @Shared @Cached InlinedBranchProfile multipleArgsProfile) {
            HashingStorage result = intersectNode.executeMultiple(frame, inliningTarget, self, args, args.length, PythonLanguage.get(inliningTarget), copyNode, noArgsProfile, multipleArgsProfile);
            LoopNode.reportLoopCount(inliningTarget, args.length);
            return createResult(self, result);
        }

        static boolean isOther(Object arg) {
            return !(PGuards.isNoValue(arg) || arg instanceof Object[]);
        }

        @Specialization(guards = "isOther(other)")
        Object doSet(VirtualFrame frame, PSet self, Object other,
                        @Bind Node inliningTarget,
                        @Shared @Cached SetNodes.IntersectOperandNode intersectNode) {
            HashingStorage result = intersectNode.execute(frame, inliningTarget, self, other, true);
            return createResult(self, result);
        }

        protected Object createResult(PSet self, HashingStorage result) {
            return PFactory.createSet(PythonLanguage.get(this), result);
        }
    }

    @Builtin(name = "intersection_update", minNumOfPositionalArgs = 1, takesVarArgs = true)
    @GenerateNodeFactory
    @ImportStatic({SpecialMethodNames.class})
    public abstract static class IntersectUpdateNode extends IntersectNode {
        protected Object createResult(PSet self, HashingStorage result) {
            // In order to be compatible w.r.t. __eq__ calls we cannot reuse self storage
            self.setDictStorage(result);
            return PNone.NONE;
        }
    }

    @Slot(value = SlotKind.nb_inplace_xor, isComplex = true)
    @GenerateNodeFactory
    public abstract static class IXorNode extends PythonBinaryBuiltinNode {

        @Specialization
        static Object doSet(VirtualFrame frame, PSet self, PBaseSet other,
                        @Bind Node inliningTarget,
                        @Cached HashingStorageXorIntoCollection xorNode) {
            xorNode.execute(frame, inliningTarget, self, other.getDictStorage(), other);
            return self;
        }

        @SuppressWarnings("unused")
        @Fallback
        Object doOr(Object self, Object other) {
            return PNotImplemented.NOT_IMPLEMENTED;
        }
    }

    @Builtin(name = "symmetric_difference", minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    @ImportStatic(PGuards.class)
    public abstract static class SymmetricDifferenceNode extends PythonBuiltinNode {

        @Specialization
        static PSet doHashingCollection(VirtualFrame frame, PSet self, PHashingCollection other,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached HashingStorageXor xorNode,
                        @Bind PythonLanguage language) {
            HashingStorage result = xorNode.executePreservingLeft(frame, inliningTarget, other.getDictStorage(), other, self.getDictStorage(), self);
            return PFactory.createSet(language, result);
        }

        @Specialization(guards = "!isPHashingCollection(other)")
        static PSet doGeneric(VirtualFrame frame, PSet self, Object other,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached GetSetStorageForXorNode getHashingStorage,
                        @Exclusive @Cached HashingStorageXor xorNode,
                        @Bind PythonLanguage language) {
            HashingStorage left = getHashingStorage.execute(frame, inliningTarget, other);
            HashingStorage right = self.getDictStorage();
            HashingStorage result = other instanceof PHashingCollection owner
                            ? xorNode.executePreservingLeft(frame, inliningTarget, left, owner, right, self)
                            : xorNode.executeWithPrivateLeft(frame, inliningTarget, left, right, self);
            return PFactory.createSet(language, result);
        }
    }

    @Builtin(name = "symmetric_difference_update", minNumOfPositionalArgs = 1, takesVarArgs = true)
    @GenerateNodeFactory
    public abstract static class SymmetricDifferenceUpdateNode extends PythonBuiltinNode {

        @Specialization(guards = "isNoValue(other)")
        @SuppressWarnings("unused")
        static PNone doSet(VirtualFrame frame, PSet self, PNone other) {
            return PNone.NONE;
        }

        @Specialization(guards = {"args.length == len", "args.length < 32"}, limit = "3")
        static PNone doCached(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Cached("args.length") int len,
                        @Shared @Cached GetSetStorageForXorNode getHashingStorage,
                        @Shared @Cached HashingStorageXorIntoCollection xorNode) {
            for (int i = 0; i < len; i++) {
                Object other = args[i];
                xorNode.execute(frame, inliningTarget, self, getHashingStorage.execute(frame, inliningTarget, other), other instanceof PHashingCollection owner ? owner : null);
            }
            return PNone.NONE;
        }

        @Specialization(replaces = "doCached")
        static PNone doSetArgs(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Shared @Cached GetSetStorageForXorNode getHashingStorage,
                        @Shared @Cached HashingStorageXorIntoCollection xorNode) {
            for (Object o : args) {
                xorNode.execute(frame, inliningTarget, self, getHashingStorage.execute(frame, inliningTarget, o), o instanceof PHashingCollection owner ? owner : null);
            }
            LoopNode.reportLoopCount(inliningTarget, args.length);
            return PNone.NONE;
        }

        static boolean isOther(Object arg) {
            return !(PGuards.isNoValue(arg) || arg instanceof Object[]);
        }

        @Specialization(guards = "isOther(other)")
        static PNone doSetOther(VirtualFrame frame, PSet self, Object other,
                        @Bind Node inliningTarget,
                        @Shared @Cached GetSetStorageForXorNode getHashingStorage,
                        @Shared @Cached HashingStorageXorIntoCollection xorNode) {
            xorNode.execute(frame, inliningTarget, self, getHashingStorage.execute(frame, inliningTarget, other), other instanceof PHashingCollection owner ? owner : null);
            return PNone.NONE;
        }
    }

    @Slot(value = SlotKind.nb_inplace_subtract, isComplex = true)
    @GenerateNodeFactory
    abstract static class ISubNode extends PythonBinaryBuiltinNode {
        @Specialization
        static PBaseSet doPBaseSet(VirtualFrame frame, PSet left, PBaseSet right,
                        @Bind Node inliningTarget,
                        @Cached SetNodes.DifferenceUpdateStorageNode diffNode) {
            diffNode.execute(frame, inliningTarget, left, right);
            return left;
        }

        @SuppressWarnings("unused")
        @Fallback
        Object doSub(Object self, Object other) {
            return PNotImplemented.NOT_IMPLEMENTED;
        }
    }

    @Builtin(name = "difference", minNumOfPositionalArgs = 1, takesVarArgs = true)
    @GenerateNodeFactory
    public abstract static class DifferenceNode extends PythonBuiltinNode {

        @Specialization(guards = "isNoValue(other)")
        static PSet doSet(@SuppressWarnings("unused") VirtualFrame frame, PSet self, @SuppressWarnings("unused") PNone other,
                        @Bind Node inliningTarget,
                        @Shared @Cached HashingStorageCopy copyNode,
                        @Bind PythonLanguage language) {
            return PFactory.createSet(language, copyNode.execute(inliningTarget, self.getDictStorage()));
        }

        @Specialization(guards = {"args.length == len", "args.length < 32"}, limit = "3")
        static PBaseSet doCached(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Cached("args.length") int len,
                        @Shared @Cached GetSetLookupOperandNode getOperand,
                        @Shared @Cached HashingStorageCopy copyNode,
                        @Shared @Cached HashingStorageDiff diffNode,
                        @Shared @Cached InlinedConditionProfile liveOperandProfile,
                        @Bind PythonLanguage language) {
            return difference(frame, self, args, len, inliningTarget, getOperand, copyNode, diffNode, liveOperandProfile, language);
        }

        @Specialization(replaces = "doCached")
        static PBaseSet doGeneric(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Shared @Cached GetSetLookupOperandNode getOperand,
                        @Shared @Cached HashingStorageCopy copyNode,
                        @Shared @Cached HashingStorageDiff diffNode,
                        @Shared @Cached InlinedConditionProfile liveOperandProfile,
                        @Bind PythonLanguage language) {
            PSet result = difference(frame, self, args, args.length, inliningTarget, getOperand, copyNode, diffNode, liveOperandProfile, language);
            LoopNode.reportLoopCount(inliningTarget, args.length);
            return result;
        }

        private static PSet difference(VirtualFrame frame, PSet self, Object[] args, int length, Node inliningTarget, GetSetLookupOperandNode getOperand,
                        HashingStorageCopy copyNode, HashingStorageDiff diffNode, InlinedConditionProfile liveOperandProfile, PythonLanguage language) {
            if (length == 0) {
                return PFactory.createSet(language, copyNode.execute(inliningTarget, self.getDictStorage()));
            }
            HashingStorage result = firstDifference(frame, self, args[0], inliningTarget, getOperand, copyNode, diffNode, liveOperandProfile);
            for (int i = 1; i < length; i++) {
                result = diffNode.executeWithFixedStorage(frame, inliningTarget, result, getOperand.execute(frame, inliningTarget, args[i]));
            }
            return PFactory.createSet(language, result);
        }

        static boolean isOther(Object arg) {
            return !(PGuards.isNoValue(arg) || arg instanceof Object[]);
        }

        @Specialization(guards = "isOther(other)")
        static PSet doSet(VirtualFrame frame, PSet self, Object other,
                        @Bind Node inliningTarget,
                        @Shared @Cached GetSetLookupOperandNode getOperand,
                        @Shared @Cached HashingStorageCopy copyNode,
                        @Shared @Cached HashingStorageDiff diffNode,
                        @Shared @Cached InlinedConditionProfile liveOperandProfile,
                        @Bind PythonLanguage language) {
            HashingStorage result = firstDifference(frame, self, other, inliningTarget, getOperand, copyNode, diffNode, liveOperandProfile);
            return PFactory.createSet(language, result);
        }

        private static HashingStorage firstDifference(VirtualFrame frame, PSet self, Object other, Node inliningTarget, GetSetLookupOperandNode getOperand,
                        HashingStorageCopy copyNode, HashingStorageDiff diffNode, InlinedConditionProfile liveOperandProfile) {
            if (liveOperandProfile.profile(inliningTarget, other instanceof PHashingCollection || other instanceof PDictView.PDictKeysView)) {
                PHashingCollection operand = getOperand.execute(frame, inliningTarget, other);
                return diffNode.execute(frame, inliningTarget, self.getDictStorage(), self, operand);
            }
            // Materializing an arbitrary iterable can mutate self, even without replacing its storage.
            HashingStorage snapshot = copyNode.execute(inliningTarget, self.getDictStorage());
            return diffNode.executeWithFixedStorage(frame, inliningTarget, snapshot, getOperand.execute(frame, inliningTarget, other));
        }
    }

    @Builtin(name = "difference_update", minNumOfPositionalArgs = 1, takesVarArgs = true, declaresExplicitSelf = true)
    @GenerateNodeFactory
    public abstract static class DifferenceUpdateNode extends PythonBuiltinNode {

        @Specialization(guards = "isNoValue(other)")
        @SuppressWarnings("unused")
        static PNone doNone(VirtualFrame frame, PSet self, PNone other) {
            return PNone.NONE;
        }

        @Specialization(guards = {"args.length == len", "args.length < 32"}, limit = "3")
        static PNone doCached(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Cached("args.length") int len,
                        @Shared @Cached GetSetLookupOperandNode getOperand,
                        @Shared @Cached SetNodes.DifferenceUpdateStorageNode diffNode) {
            for (int i = 0; i < len; i++) {
                diffNode.execute(frame, inliningTarget, self, getOperand.execute(frame, inliningTarget, args[i]));
            }
            return PNone.NONE;
        }

        @Specialization(replaces = "doCached")
        static PNone doSet(VirtualFrame frame, PSet self, Object[] args,
                        @Bind Node inliningTarget,
                        @Shared @Cached GetSetLookupOperandNode getOperand,
                        @Shared @Cached SetNodes.DifferenceUpdateStorageNode diffNode) {
            for (Object o : args) {
                diffNode.execute(frame, inliningTarget, self, getOperand.execute(frame, inliningTarget, o));
            }
            LoopNode.reportLoopCount(inliningTarget, args.length);
            return PNone.NONE;
        }

        @Specialization
        static PNone doSet(VirtualFrame frame, PSet self, Object other,
                        @Bind Node inliningTarget,
                        @Shared @Cached GetSetLookupOperandNode getOperand,
                        @Shared @Cached SetNodes.DifferenceUpdateStorageNode diffNode) {
            diffNode.execute(frame, inliningTarget, self, getOperand.execute(frame, inliningTarget, other));
            return PNone.NONE;
        }
    }

    @Builtin(name = "remove", minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    abstract static class RemoveNode extends PythonBinaryBuiltinNode {
        @Specialization
        static Object remove(VirtualFrame frame, PSet self, Object key,
                        @Bind Node inliningTarget,
                        @Cached BaseSetBuiltins.ConvertKeyNode conv,
                        @Cached PySetDiscard discardNode,
                        @Cached PRaiseNode raiseNode) {
            if (!discardNode.execute(frame, inliningTarget, self, conv.execute(inliningTarget, key))) {
                throw raiseNode.raise(inliningTarget, PythonErrorType.KeyError, new Object[]{key});
            }
            return PNone.NONE;
        }
    }

    @Builtin(name = "discard", minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    abstract static class DiscardNode extends PythonBinaryBuiltinNode {
        @Specialization
        static Object discard(VirtualFrame frame, PSet self, Object key,
                        @Bind Node inliningTarget,
                        @Cached BaseSetBuiltins.ConvertKeyNode conv,
                        @Cached PySetDiscard discardNode) {
            discardNode.execute(frame, inliningTarget, self, conv.execute(inliningTarget, key));
            return PNone.NONE;
        }
    }

    @Builtin(name = "pop", minNumOfPositionalArgs = 1, maxNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class PopNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object remove(PSet self,
                        @Bind Node inliningTarget,
                        @Cached HashingStoragePop popNode,
                        @Cached PRaiseNode raiseNode) {
            Object[] result = popNode.execute(inliningTarget, self.getDictStorage(), self);
            if (result != null) {
                return result[0];
            }
            throw raiseNode.raise(inliningTarget, PythonErrorType.KeyError, ErrorMessages.POP_FROM_EMPTY_SET);
        }
    }
}
