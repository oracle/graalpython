/*
 * Copyright (c) 2023, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.nodes.argument.keywords;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.RuntimeError;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T_KEYS;

import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage;
import com.oracle.graal.python.builtins.objects.common.EmptyStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap;
import com.oracle.graal.python.builtins.objects.common.PHashingCollection.StorageChangedException;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.list.PList;
import com.oracle.graal.python.builtins.objects.str.StringNodes;
import com.oracle.graal.python.builtins.objects.type.TpSlots.GetCachedTpSlotsNode;
import com.oracle.graal.python.lib.PyObjectCallMethodObjArgs;
import com.oracle.graal.python.lib.PyObjectGetItem;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.builtins.ListNodes;
import com.oracle.graal.python.nodes.object.BuiltinClassProfiles.IsBuiltinObjectProfile;
import com.oracle.graal.python.nodes.object.GetClassNode.GetPythonObjectClassNode;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.profiles.InlinedLoopConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

@GenerateUncached
@GenerateInline(false) // footprint reduction 48 -> 30
public abstract class ConcatDictToStorageNode extends PNodeWithContext {
    public abstract HashingStorage execute(VirtualFrame frame, HashingStorage dest, Object other) throws SameDictKeyException, NonMappingException;

    // @Exclusive for truffle-interpreted-performance
    @Specialization(guards = "hasBuiltinDictIter(inliningTarget, other, getClassNode, getSlots)", limit = "1")
    static HashingStorage doBuiltinDictEmptyDest(@SuppressWarnings("unused") EmptyStorage dest, PDict other,
                    @Bind Node inliningTarget,
                    @SuppressWarnings("unused") @Exclusive @Cached GetPythonObjectClassNode getClassNode,
                    @SuppressWarnings("unused") @Exclusive @Cached GetCachedTpSlotsNode getSlots,
                    @Cached HashingStorageNodes.HashingStorageCopy copyNode) {
        return copyNode.execute(inliningTarget, other.getDictStorage());
    }

    @Specialization(guards = "hasBuiltinDictIter(inliningTarget, other, getClassNode, getSlots)", limit = "1")
    static HashingStorage doBuiltinDict(VirtualFrame frame, HashingStorage dest, PDict other,
                    @Bind Node inliningTarget,
                    @SuppressWarnings("unused") @Exclusive @Cached GetPythonObjectClassNode getClassNode,
                    @SuppressWarnings("unused") @Exclusive @Cached GetCachedTpSlotsNode getSlots,
                    @Exclusive @Cached PrivateHashingStorageHasKey resultHasKey,
                    @Exclusive @Cached HashingStorageNodes.HashingStorageSetItem resultSetItem,
                    @Cached PRaiseNode raiseNode,
                    @Cached HashingStorageNodes.HashingStorageLen lenNode,
                    @Cached HashingStorageNodes.HashingStorageGetIterator getIterator,
                    @Cached HashingStorageNodes.HashingStorageIteratorNext iterNext,
                    @Cached HashingStorageNodes.HashingStorageIteratorKey iterKey,
                    @Cached InlinedBranchProfile storageChangedProfile,
                    @Cached HashingStorageNodes.HashingStorageIteratorValue iterValue,
                    @Exclusive @Cached InlinedLoopConditionProfile loopProfile,
                    @Exclusive @Cached StringNodes.CastToTruffleStringChecked0Node castToStringNode,
                    @Exclusive @Cached InlinedBranchProfile sameKeyProfile) throws SameDictKeyException {
        HashingStorage result = dest;
        HashingStorage otherStorage = other.getDictStorage();
        int initialSize = lenNode.execute(inliningTarget, otherStorage);
        HashingStorageNodes.HashingStorageIterator it = getIterator.execute(inliningTarget, otherStorage);
        while (loopProfile.profile(inliningTarget, iterNext.execute(inliningTarget, otherStorage, it))) {
            Object key = iterKey.execute(inliningTarget, otherStorage, it);
            Object value = iterValue.execute(inliningTarget, otherStorage, it);
            if (resultHasKey.execute(frame, inliningTarget, result, key)) {
                sameKeyProfile.enter(inliningTarget);
                TruffleString keyName = castToStringNode.cast(inliningTarget, key, ErrorMessages.KEYWORDS_S_MUST_BE_STRINGS);
                throw new SameDictKeyException(keyName);
            }
            result = resultSetItem.execute(frame, inliningTarget, result, key, value);
            HashingStorage current = other.getDictStorage();
            if (initialSize != lenNode.execute(inliningTarget, current)) {
                throw raiseNode.raise(inliningTarget, RuntimeError, ErrorMessages.MUTATED_DURING_UPDATE, "dict");
            }
            if (current != otherStorage) {
                storageChangedProfile.enter(inliningTarget);
                it.checkStorageTransition(otherStorage, current);
                otherStorage = current;
            }
        }
        return result;
    }

    // Not using @Fallback because of GR-43912
    static boolean isFallback(Node inliningTarget, Object other, GetPythonObjectClassNode getClassNode, GetCachedTpSlotsNode getSlots) {
        return !(other instanceof PDict otherDict && PGuards.hasBuiltinDictIter(inliningTarget, otherDict, getClassNode, getSlots));
    }

    @Specialization(guards = "isFallback(inliningTarget, other, getClassNode, getSlots)", limit = "1")
    static HashingStorage doMapping(VirtualFrame frame, HashingStorage dest, Object other,
                    @Bind Node inliningTarget,
                    @SuppressWarnings("unused") @Exclusive @Cached GetPythonObjectClassNode getClassNode,
                    @SuppressWarnings("unused") @Exclusive @Cached GetCachedTpSlotsNode getSlots,
                    @Exclusive @Cached InlinedBranchProfile sameKeyProfile,
                    @Exclusive @Cached StringNodes.CastToTruffleStringChecked0Node castToStringNode,
                    @Cached PyObjectCallMethodObjArgs callKeys,
                    @Cached IsBuiltinObjectProfile errorProfile,
                    @Cached ListNodes.FastConstructListNode asList,
                    @Exclusive @Cached PrivateHashingStorageHasKey resultHasKey,
                    @Exclusive @Cached HashingStorageNodes.HashingStorageSetItem resultSetItem,
                    @Cached SequenceStorageNodes.GetItemScalarNode sequenceGetItem,
                    @Exclusive @Cached InlinedLoopConditionProfile loopProfile,
                    @Cached PyObjectGetItem getItem) throws SameDictKeyException, NonMappingException {
        HashingStorage result = dest;
        try {
            PList keys = asList.execute(frame, inliningTarget, callKeys.execute(frame, inliningTarget, other, T_KEYS));
            SequenceStorage keysStorage = keys.getSequenceStorage();
            int keysLen = keysStorage.length();
            loopProfile.profileCounted(inliningTarget, keysLen);
            for (int i = 0; loopProfile.inject(inliningTarget, i < keysLen); i++) {
                Object key = sequenceGetItem.execute(inliningTarget, keysStorage, i);
                if (resultHasKey.execute(frame, inliningTarget, result, key)) {
                    sameKeyProfile.enter(inliningTarget);
                    TruffleString keyName = castToStringNode.cast(inliningTarget, key, ErrorMessages.KEYWORDS_S_MUST_BE_STRINGS);
                    throw new SameDictKeyException(keyName);
                }
                Object value = getItem.execute(frame, inliningTarget, other, key);
                result = resultSetItem.execute(frame, inliningTarget, result, key, value);
            }
            return result;
        } catch (PException e) {
            e.expectAttributeError(inliningTarget, errorProfile);
            throw new NonMappingException(other);
        }
    }

    /**
     * Checks for a duplicate key in the private storage being assembled for a call's keyword
     * arguments. The bytecode's accumulator is never passed to Python, so callbacks from probing
     * this storage can only mutate the input mappings.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    abstract static class PrivateHashingStorageHasKey extends Node {
        abstract boolean execute(Frame frame, Node inliningTarget, HashingStorage self, Object key);

        @Specialization(guards = "isEconomicMapOrEmpty(self)")
        static boolean economicMap(Frame frame, Node inliningTarget, HashingStorage self, Object key,
                        @Cached PyObjectHashNode hashNode,
                        @Cached InlinedConditionProfile isEconomicMapProfile,
                        @Cached ObjectHashMap.GetNode getNode) {
            // We must not omit the potentially side-effecting call to __hash__.
            long hash = hashNode.execute(frame, inliningTarget, key);
            return isEconomicMapProfile.profile(inliningTarget, self instanceof EconomicMapStorage) &&
                            getNode.executeAssumingStableStorage(frame, inliningTarget, (EconomicMapStorage) self, key, hash) != null;
        }

        @Specialization(guards = "!isEconomicMapOrEmpty(self)")
        static boolean otherStorage(Frame frame, Node inliningTarget, HashingStorage self, Object key,
                        @Cached HashingStorageNodes.HashingStorageGetItemWithHash getNode) {
            try {
                return getNode.execute(frame, inliningTarget, self, key, -1, null) != null;
            } catch (StorageChangedException e) {
                // The accumulator owns its storage independently of the mappings being unpacked.
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }
    }
}
