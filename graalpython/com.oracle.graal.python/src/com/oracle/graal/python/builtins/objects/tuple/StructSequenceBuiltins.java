/*
 * Copyright (c) 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.objects.tuple;

import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readPtrField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readStructArrayPtrField;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.NULLPTR;
import static com.oracle.graal.python.nodes.SpecialMethodNames.J___REDUCE__;
import static com.oracle.graal.python.nodes.StringLiterals.T_COMMA_SPACE;
import static com.oracle.graal.python.nodes.StringLiterals.T_EQ;
import static com.oracle.graal.python.nodes.StringLiterals.T_LPAREN;
import static com.oracle.graal.python.nodes.StringLiterals.T_RPAREN;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.NotImplementedError;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.TypeError;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_TRUFFLESTRING_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;

import java.util.ArrayList;
import java.util.List;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.annotations.Slot;
import com.oracle.graal.python.annotations.Slot.SlotKind;
import com.oracle.graal.python.builtins.CoreFunctions;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.PythonBuiltins;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CExtNodes;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.SetItemNode;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.function.PKeyword;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.lib.PyNumberAsSizeNode;
import com.oracle.graal.python.lib.PyObjectReprAsTruffleStringNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.HiddenAttr;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.attributes.ReadAttributeFromObjectNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonVarargsBuiltinNode;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.storage.NativeSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.ObjectSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateNodeFactory;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedLoopConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleStringBuilder;
import com.oracle.truffle.api.strings.TruffleStringBuilderUTF32;

@CoreFunctions(extendClasses = {
                PythonBuiltinClassType.PStatResult,
                PythonBuiltinClassType.PStatvfsResult,
                PythonBuiltinClassType.PTerminalSize,
                PythonBuiltinClassType.PUnameResult,
                PythonBuiltinClassType.PStructTime,
                PythonBuiltinClassType.PProfilerEntry,
                PythonBuiltinClassType.PProfilerSubentry,
                PythonBuiltinClassType.PStructPasswd,
                PythonBuiltinClassType.PStructRusage,
                PythonBuiltinClassType.PVersionInfo,
                PythonBuiltinClassType.PWindowsVersion,
                PythonBuiltinClassType.PFlags,
                PythonBuiltinClassType.PFloatInfo,
                PythonBuiltinClassType.PIntInfo,
                PythonBuiltinClassType.PHashInfo,
                PythonBuiltinClassType.PThreadInfo,
                PythonBuiltinClassType.PUnraisableHookArgs,
                PythonBuiltinClassType.PExceptHookArgs})
public final class StructSequenceBuiltins extends PythonBuiltins {

    public static final TpSlots SLOTS = StructSequenceBuiltinsSlotsGen.SLOTS;

    @Override
    protected List<? extends NodeFactory<? extends PythonBuiltinBaseNode>> getNodeFactories() {
        return StructSequenceBuiltinsFactory.getFactories();
    }

    @GenerateInline
    @GenerateCached(false)
    abstract static class GetSizeNode extends Node {
        public abstract int execute(VirtualFrame frame, Node inliningTarget, Object type, TruffleString key);

        @Specialization
        static int doPBCT(VirtualFrame frame, Node inliningTarget, PythonBuiltinClassType type, TruffleString key,
                        @Shared @Cached ReadAttributeFromObjectNode read,
                        @Shared @Cached PyNumberAsSizeNode asSizeNode) {
            return doGeneric(frame, inliningTarget, PythonContext.get(inliningTarget).lookupType(type), key, read, asSizeNode);
        }

        @Fallback
        static int doGeneric(VirtualFrame frame, Node inliningTarget, Object type, TruffleString key,
                        @Shared @Cached ReadAttributeFromObjectNode read,
                        @Shared @Cached PyNumberAsSizeNode asSizeNode) {
            return asSizeNode.executeExact(frame, inliningTarget, read.execute(frame, type, key));
        }
    }

    @GenerateInline
    @GenerateCached(false)
    abstract static class GetFieldNamesNode extends Node {
        public abstract TruffleString[] execute(Node inliningTarget, Object type);

        @Specialization
        static TruffleString[] doPBCT(Node inliningTarget, PythonBuiltinClassType type,
                        @Shared @Cached HiddenAttr.ReadNode readNode) {
            return doManaged(inliningTarget, PythonContext.get(inliningTarget).lookupType(type), readNode);
        }

        @Specialization
        static TruffleString[] doManaged(Node inliningTarget, PythonManagedClass type,
                        @Shared @Cached HiddenAttr.ReadNode readNode) {
            return (TruffleString[]) readNode.execute(inliningTarget, type, HiddenAttr.STRUCTSEQ_FIELD_NAMES, EMPTY_TRUFFLESTRING_ARRAY);
        }

        @Specialization
        @TruffleBoundary
        static TruffleString[] doNative(PythonAbstractNativeObject type) {
            long membersPtr = readPtrField(type.getPtr(), CFields.PyTypeObject__tp_members);
            List<TruffleString> members = new ArrayList<>();
            if (membersPtr != NULLPTR) {
                for (int i = 0;; i++) {
                    long memberNamePtr = readStructArrayPtrField(membersPtr, i, CFields.PyMemberDef__name);
                    if (memberNamePtr == NULLPTR) {
                        break;
                    }
                    TruffleString name = CExtNodes.FromCharPointerNode.executeUncached(memberNamePtr);
                    members.add(name);
                }
            }
            return members.toArray(new TruffleString[0]);
        }
    }

    @Slot(value = SlotKind.tp_repr, isComplex = true)
    @GenerateNodeFactory
    abstract static class ReprNode extends PythonUnaryBuiltinNode {

        @Specialization
        static TruffleString repr(VirtualFrame frame, PTuple self,
                        @Bind Node inliningTarget,
                        @Cached GetClassNode getClassNode,
                        @Cached GetFieldNamesNode getFieldNamesNode,
                        @Cached TypeNodes.GetTpNameNode getTpNameNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Cached PyObjectReprAsTruffleStringNode reprNode,
                        @Cached InlinedLoopConditionProfile loopProfile,
                        @Cached TruffleStringBuilder.AppendStringNode appendStringNode,
                        @Cached TruffleStringBuilder.ToStringNode toStringNode) {
            Object type = getClassNode.execute(inliningTarget, self);
            TruffleStringBuilderUTF32 sb = TruffleStringBuilder.createUTF32();
            appendStringNode.execute(sb, getTpNameNode.execute(inliningTarget, type));
            appendStringNode.execute(sb, T_LPAREN);
            SequenceStorage tupleStore = self.getSequenceStorage();
            int visibleSize = tupleStore.length();
            TruffleString[] fieldNames = getFieldNamesNode.execute(inliningTarget, type);
            loopProfile.profileCounted(inliningTarget, visibleSize);
            // Keep a single call site for recursively inlined repr implementations.
            for (int i = 0; loopProfile.inject(inliningTarget, i < visibleSize); i++) {
                if (i > 0) {
                    appendStringNode.execute(sb, T_COMMA_SPACE);
                }
                appendStringNode.execute(sb, fieldNames[i]);
                appendStringNode.execute(sb, T_EQ);
                appendStringNode.execute(sb, reprNode.execute(frame, inliningTarget, getItemNode.execute(inliningTarget, tupleStore, i)));
            }
            LoopNode.reportLoopCount(inliningTarget, visibleSize);
            appendStringNode.execute(sb, T_RPAREN);
            return toStringNode.execute(sb);
        }
    }

    @Builtin(name = J___REDUCE__, minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class ReduceNode extends PythonUnaryBuiltinNode {

        @Specialization
        static PTuple reduce(VirtualFrame frame, PTuple self,
                        @Bind Node inliningTarget,
                        @Cached GetClassNode getClass,
                        @Cached GetSizeNode getSizeNode,
                        @Cached GetFieldNamesNode getFieldNamesNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getSeqItem,
                        @Cached SequenceStorageNodes.GetItemSliceNode getSeqSlice,
                        @Cached SetItemNode dictSetItem,
                        @Cached PRaiseNode raiseNode,
                        @Bind PythonLanguage language) {
            SequenceStorage storage = self.getSequenceStorage();
            Object type = getClass.execute(inliningTarget, self);
            int nFields = getSizeNode.execute(frame, inliningTarget, type, StructSequence.T_N_FIELDS);
            int nVisibleFields = storage.length();
            int nUnnamedFields = getSizeNode.execute(frame, inliningTarget, type, StructSequence.T_N_UNNAMED_FIELDS);
            PTuple tuple = PFactory.createTuple(language, getSeqSlice.execute(storage, 0, nVisibleFields, 1, nVisibleFields));
            PDict dict = PFactory.createDict(language);
            if (nFields > nVisibleFields) {
                if (storage instanceof NativeSequenceStorage) {
                    // TODO Native storage conversion wouldn't preserve the items past length
                    throw raiseNode.raise(inliningTarget, NotImplementedError, ErrorMessages.UNSUPPORTED_ACCESS_OF_STRUCT_SEQUENCE_NATIVE_STORAGE);
                }
                assert storage.getCapacity() >= nFields;
                TruffleString[] fieldNames = getFieldNamesNode.execute(inliningTarget, type);
                for (int i = nVisibleFields; i < nFields; i++) {
                    TruffleString n = fieldNames[i - nUnnamedFields];
                    // We're reading past length, GetItemScalarNode doesn't do a bounds check
                    dictSetItem.execute(inliningTarget, dict, n, getSeqItem.execute(inliningTarget, storage, i));
                }
                LoopNode.reportLoopCount(inliningTarget, nFields - nVisibleFields);
            }
            return PFactory.createTuple(language, new Object[]{type, PFactory.createTuple(language, new Object[]{tuple, dict})});
        }
    }

    @Builtin(name = "__replace__", minNumOfPositionalArgs = 1, takesVarArgs = true, takesVarKeywordArgs = true, doc = "Return a copy of the structure with new values for the specified fields.")
    @GenerateNodeFactory
    abstract static class ReplaceNode extends PythonVarargsBuiltinNode {

        @Specialization
        static PTuple replace(VirtualFrame frame, PTuple self, @SuppressWarnings("unused") Object[] args, PKeyword[] changes,
                        @Bind Node inliningTarget,
                        @Cached GetClassNode getClassNode,
                        @Cached GetSizeNode getSizeNode,
                        @Cached GetFieldNamesNode getFieldNamesNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Cached TypeNodes.GetInstanceShape getInstanceShapeNode,
                        @Cached TruffleString.EqualNode equalNode,
                        @Cached PRaiseNode raiseNode,
                        @Bind PythonLanguage language) {
            if (args.length > 0) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.STRUCTSEQ_REPLACE_NO_POSITIONAL);
            }
            Object type = getClassNode.execute(inliningTarget, self);
            int nFields = getSizeNode.execute(frame, inliningTarget, type, StructSequence.T_N_FIELDS);
            int nUnnamedFields = getSizeNode.execute(frame, inliningTarget, type, StructSequence.T_N_UNNAMED_FIELDS);
            if (nUnnamedFields > 0) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.STRUCTSEQ_REPLACE_UNNAMED, StructSequence.getTpName(type));
            }

            SequenceStorage storage = self.getSequenceStorage();
            Object[] values = new Object[nFields];
            for (int i = 0; i < nFields; i++) {
                values[i] = getItemNode.execute(inliningTarget, storage, i);
            }
            LoopNode.reportLoopCount(inliningTarget, nFields);

            TruffleString[] fieldNames = getFieldNamesNode.execute(inliningTarget, type);
            boolean[] matched = new boolean[changes.length];
            for (int i = 0; i < nFields; i++) {
                for (int j = 0; j < changes.length; j++) {
                    if (equalNode.execute(fieldNames[i], changes[j].getName(), TS_ENCODING)) {
                        values[i] = changes[j].getValue();
                        matched[j] = true;
                        break;
                    }
                }
            }
            LoopNode.reportLoopCount(inliningTarget, nFields);

            checkUnexpected(changes, matched, inliningTarget, raiseNode, language);
            return PFactory.createTuple(type, getInstanceShapeNode.execute(type), new ObjectSequenceStorage(values, storage.length()));
        }

        @TruffleBoundary
        private static void checkUnexpected(PKeyword[] changes, boolean[] matched, Node inliningTarget, PRaiseNode raiseNode, PythonLanguage language) {
            ArrayList<Object> unexpected = new ArrayList<>();
            for (int i = 0; i < changes.length; i++) {
                if (!matched[i]) {
                    unexpected.add(changes[i].getName());
                }
            }
            if (!unexpected.isEmpty()) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.STRUCTSEQ_REPLACE_UNEXPECTED, PFactory.createList(language, unexpected.toArray()));
            }
        }
    }
}
