/*
 * Copyright (c) 2021, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.modules.functools;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.FutureWarning;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.TypeError;
import static com.oracle.graal.python.nodes.ErrorMessages.INVALID_PARTIAL_STATE;
import static com.oracle.graal.python.nodes.ErrorMessages.S_ARG_MUST_BE_CALLABLE;
import static com.oracle.graal.python.nodes.ErrorMessages.WARN_PARTIAL_WILL_BE_METHOD_DESCRIPTOR;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.J___DICT__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___MODULE__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___QUALNAME__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.J___CLASS_GETITEM__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.J___REDUCE__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.J___SETSTATE__;
import static com.oracle.graal.python.nodes.StringLiterals.T_COMMA_SPACE;
import static com.oracle.graal.python.nodes.StringLiterals.T_DOT;
import static com.oracle.graal.python.nodes.StringLiterals.T_ELLIPSIS;
import static com.oracle.graal.python.nodes.StringLiterals.T_EQ;
import static com.oracle.graal.python.nodes.StringLiterals.T_LPAREN;
import static com.oracle.graal.python.nodes.StringLiterals.T_RPAREN;

import java.util.List;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.annotations.Slot;
import com.oracle.graal.python.annotations.Slot.SlotKind;
import com.oracle.graal.python.annotations.Slot.SlotSignature;
import com.oracle.graal.python.builtins.CoreFunctions;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.PythonBuiltins;
import com.oracle.graal.python.builtins.modules.WarningsModuleBuiltins;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageAddKeywords;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageCopy;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKey;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorNext;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorValue;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageLen;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.function.PKeyword;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotDescrGet.DescrGetBuiltinNode;
import com.oracle.graal.python.lib.PyCallableCheckNode;
import com.oracle.graal.python.lib.PyDictCheckExactNode;
import com.oracle.graal.python.lib.PyDictCheckNode;
import com.oracle.graal.python.lib.PyObjectGetAttr;
import com.oracle.graal.python.lib.PyObjectReprAsTruffleStringNode;
import com.oracle.graal.python.lib.PyObjectStrAsTruffleStringNode;
import com.oracle.graal.python.lib.PyTupleCheckExactNode;
import com.oracle.graal.python.lib.PyTupleCheckNode;
import com.oracle.graal.python.lib.PyTupleGetItem;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.argument.keywords.MappingToKeywordsNode.HashingStorageToKeywords;
import com.oracle.graal.python.nodes.builtins.TupleNodes;
import com.oracle.graal.python.nodes.call.CallNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonVarargsBuiltinNode;
import com.oracle.graal.python.nodes.object.DeleteDictNode;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.nodes.object.GetDictIfExistsNode;
import com.oracle.graal.python.nodes.object.GetOrCreateDictNode;
import com.oracle.graal.python.nodes.object.SetDictNode;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateNodeFactory;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.profiles.InlinedLoopConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleStringBuilder;
import com.oracle.truffle.api.strings.TruffleStringBuilder.AppendStringNode;
import com.oracle.truffle.api.strings.TruffleStringBuilderUTF32;

@CoreFunctions(extendClasses = PythonBuiltinClassType.PPartial)
public final class PartialBuiltins extends PythonBuiltins {
    public static Object[] getNewPartialArgs(PPartial partial, Object[] args, Node inliningTarget, InlinedConditionProfile hasArgsProfile) {
        Object[] newArgs;
        Object[] pArgs = partial.getArgs();
        if (hasArgsProfile.profile(inliningTarget, args.length > 0)) {
            newArgs = new Object[pArgs.length + args.length];
            PythonUtils.arraycopy(pArgs, 0, newArgs, 0, pArgs.length);
            PythonUtils.arraycopy(args, 0, newArgs, pArgs.length, args.length);
        } else {
            newArgs = pArgs;
        }
        return newArgs;
    }

    public static final TpSlots SLOTS = PartialBuiltinsSlotsGen.SLOTS;

    @Override
    protected List<? extends NodeFactory<? extends PythonBuiltinBaseNode>> getNodeFactories() {
        return PartialBuiltinsFactory.getFactories();
    }

    @Slot(value = SlotKind.tp_descr_get, isComplex = true)
    @GenerateNodeFactory
    abstract static class PartialDescrGetNode extends DescrGetBuiltinNode {
        @Specialization
        static Object get(VirtualFrame frame, PPartial self, Object obj, @SuppressWarnings("unused") Object type,
                        @Cached WarningsModuleBuiltins.WarnNode warnNode) {
            if (!(obj instanceof PNone)) {
                warnNode.warnEx(frame, FutureWarning, WARN_PARTIAL_WILL_BE_METHOD_DESCRIPTOR, 1);
            }
            return self;
        }
    }

    // functools.partial(func, /, *args, **keywords)
    @Slot(value = SlotKind.tp_new, isComplex = true)
    @SlotSignature(name = "partial", minNumOfPositionalArgs = 2, numOfPositionalOnlyArgs = 2, parameterNames = {"$cls", "func"}, takesVarArgs = true, takesVarKeywordArgs = true)
    @GenerateNodeFactory
    public abstract static class PartialNewNode extends PythonBuiltinNode {
        @Specialization
        static Object createPartial(VirtualFrame frame, Object cls, Object function, Object[] args, PKeyword[] keywords,
                        @Bind Node inliningTarget,
                        @Bind PythonLanguage language,
                        @Cached GetDictIfExistsNode getDict,
                        @Cached InlinedConditionProfile flattenProfile,
                        @Cached InlinedConditionProfile hasArgsProfile,
                        @Cached InlinedConditionProfile hasExistingKeywordsProfile,
                        @Cached InlinedConditionProfile hasKeywordsProfile,
                        @Cached HashingStorageLen lenNode,
                        @Cached HashingStorageCopy copyNode,
                        @Cached HashingStorageAddKeywords addKeywordsNode,
                        @Cached PyCallableCheckNode callableCheckNode,
                        @Cached TypeNodes.GetInstanceShape getInstanceShape,
                        @Cached PRaiseNode raiseNode) {
            HashingStorage kwStorage = null;
            if (flattenProfile.profile(inliningTarget, function instanceof PPartial && getDict.execute(function) == null)) {
                PPartial partial = (PPartial) function;
                function = partial.getFn();
                args = getNewPartialArgs(partial, args, inliningTarget, hasArgsProfile);
                kwStorage = partial.getKw().getDictStorage();
            } else if (!callableCheckNode.execute(inliningTarget, function)) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, S_ARG_MUST_BE_CALLABLE, "the first");
            }

            boolean hasKeywords = hasKeywordsProfile.profile(inliningTarget, keywords.length > 0);
            PDict funcKwDict;
            if (hasExistingKeywordsProfile.profile(inliningTarget, kwStorage != null && lenNode.execute(inliningTarget, kwStorage) > 0)) {
                funcKwDict = PFactory.createDict(language, copyNode.execute(inliningTarget, kwStorage));
                if (hasKeywords) {
                    addKeywordsNode.execute(frame, inliningTarget, keywords, funcKwDict);
                }
            } else if (hasKeywords) {
                funcKwDict = PFactory.createDict(language, keywords);
            } else {
                funcKwDict = PFactory.createDict(language);
            }
            return PFactory.createPartial(cls, getInstanceShape.execute(cls), function, args, funcKwDict);
        }
    }

    @Builtin(name = "func", minNumOfPositionalArgs = 1, isGetter = true, doc = "function object to use in future partial calls")
    @GenerateNodeFactory
    public abstract static class PartialFuncNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object doGet(PPartial self) {
            return self.getFn();
        }
    }

    @Builtin(name = "args", minNumOfPositionalArgs = 1, isGetter = true, doc = "tuple of arguments to future partial calls")
    @GenerateNodeFactory
    public abstract static class PartialArgsNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object doGet(PPartial self,
                        @Bind PythonLanguage language) {
            return self.getArgsTuple(language);
        }
    }

    @Builtin(name = J___DICT__, minNumOfPositionalArgs = 1, maxNumOfPositionalArgs = 2, isGetter = true, isSetter = true)
    @GenerateNodeFactory
    @ImportStatic(PGuards.class)
    public abstract static class PartialDictNode extends PythonBinaryBuiltinNode {
        @Specialization(guards = "isNoValue(mapping)")
        static Object getDict(PPartial self, @SuppressWarnings("unused") PNone mapping,
                        @Bind Node inliningTarget,
                        @Cached GetOrCreateDictNode getDict) {
            return getDict.execute(inliningTarget, self);
        }

        @Specialization
        static Object setDict(PPartial self, PDict mapping,
                        @Bind Node inliningTarget,
                        @Cached SetDictNode setDict) {
            setDict.execute(inliningTarget, self, mapping);
            return PNone.NONE;
        }

        @Specialization(guards = {"!isNoValue(mapping)", "!isDict(mapping)"})
        static Object setDict(@SuppressWarnings("unused") PPartial self, Object mapping,
                        @Bind Node inliningTarget) {
            throw PRaiseNode.raiseStatic(inliningTarget, TypeError, ErrorMessages.DICT_MUST_BE_SET_TO_DICT, mapping);
        }
    }

    @Builtin(name = "keywords", minNumOfPositionalArgs = 1, isGetter = true, doc = "dictionary of keyword arguments to future partial calls")
    @GenerateNodeFactory
    public abstract static class PartialKeywordsNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object doGet(PPartial self,
                        @Bind PythonLanguage language) {
            return self.getOrCreateKw(language);
        }
    }

    @Builtin(name = J___REDUCE__, minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class PartialReduceNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object reduce(PPartial self,
                        @Bind Node inliningTarget,
                        @Cached GetClassNode getClassNode,
                        @Cached GetDictIfExistsNode getDictIfExistsNode,
                        @Cached GetOrCreateDictNode getOrCreateDictNode,
                        @Bind PythonLanguage language) {
            final PDict dict;
            if (self.getShape().getPropertyCount() > 0) {
                dict = getOrCreateDictNode.execute(inliningTarget, self);
            } else {
                dict = getDictIfExistsNode.execute(self);
            }
            final Object type = getClassNode.execute(inliningTarget, self);
            final PTuple fnTuple = PFactory.createTuple(language, new Object[]{self.getFn()});
            final PTuple argsTuple = PFactory.createTuple(language, new Object[]{self.getFn(), self.getArgsTuple(language), self.getKw(), (dict != null) ? dict : PNone.NONE});
            return PFactory.createTuple(language, new Object[]{type, fnTuple, argsTuple});
        }
    }

    @Builtin(name = J___SETSTATE__, minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    public abstract static class PartialSetStateNode extends PythonBinaryBuiltinNode {

        @Specialization
        static Object setState(VirtualFrame frame, PPartial self, Object state,
                        @Bind Node inliningTarget,
                        @Cached SetDictNode setDictNode,
                        @Cached DeleteDictNode deleteDictNode,
                        @Cached SequenceNodes.GetSequenceStorageNode storageNode,
                        @Cached SequenceStorageNodes.ToArrayNode arrayNode,
                        @Cached PyCallableCheckNode callableCheckNode,
                        @Cached PyTupleCheckNode tupleCheckNode,
                        @Cached PyTupleCheckExactNode tupleCheckExactNode,
                        @Cached PyDictCheckNode dictCheckNode,
                        @Cached PyDictCheckExactNode dictCheckExactNode,
                        @Cached PyTupleGetItem getItemNode,
                        @Cached TupleNodes.ConstructTupleNode constructTupleNode,
                        @Cached TupleNodes.GetTupleStorage getTupleStorage,
                        @Cached HashingStorageCopy copyStorageNode,
                        @Bind PythonLanguage language,
                        @Cached PRaiseNode raiseNode) {
            if (!tupleCheckNode.execute(inliningTarget, state) || getTupleStorage.execute(inliningTarget, state).length() != 4) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, INVALID_PARTIAL_STATE);
            }

            final Object function = getItemNode.execute(inliningTarget, state, 0);
            final Object fnArgs = getItemNode.execute(inliningTarget, state, 1);
            final Object fnKwargs = getItemNode.execute(inliningTarget, state, 2);
            final Object dict = getItemNode.execute(inliningTarget, state, 3);

            if (!callableCheckNode.execute(inliningTarget, function) ||
                            !tupleCheckNode.execute(inliningTarget, fnArgs) ||
                            (fnKwargs != PNone.NONE && !PGuards.isDict(fnKwargs)) ||
                            (dict != PNone.NONE && !dictCheckNode.execute(inliningTarget, dict))) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, INVALID_PARTIAL_STATE);
            }

            self.setFn(function);

            final PTuple fnArgsTuple;
            if (fnArgs instanceof PTuple && tupleCheckExactNode.execute(inliningTarget, fnArgs)) {
                fnArgsTuple = (PTuple) fnArgs;
            } else {
                fnArgsTuple = constructTupleNode.execute(frame, fnArgs);
            }
            self.setArgs(inliningTarget, fnArgsTuple, storageNode, arrayNode);

            final PDict fnKwargsDict;
            if (fnKwargs == PNone.NONE) {
                fnKwargsDict = PFactory.createDict(language);
            } else if (!dictCheckExactNode.execute(inliningTarget, fnKwargs)) {
                fnKwargsDict = PFactory.createDict(language, copyStorageNode.execute(inliningTarget, ((PDict) fnKwargs).getDictStorage()));
            } else {
                fnKwargsDict = (PDict) fnKwargs;
            }
            self.setKw(fnKwargsDict);

            if (dict == PNone.NONE) {
                deleteDictNode.execute(self);
            } else {
                assert dict instanceof PDict;
                setDictNode.execute(inliningTarget, self, (PDict) dict);
            }

            return PNone.NONE;
        }

        @Fallback
        @SuppressWarnings("unused")
        static Object fallback(Object self, Object state,
                        @Bind Node inliningTarget) {
            throw PRaiseNode.raiseStatic(inliningTarget, PythonBuiltinClassType.TypeError, INVALID_PARTIAL_STATE);
        }
    }

    @Slot(value = SlotKind.tp_call, isComplex = true)
    @SlotSignature(minNumOfPositionalArgs = 1, takesVarArgs = true, takesVarKeywordArgs = true)
    @GenerateNodeFactory
    protected abstract static class PartialCallNode extends PythonVarargsBuiltinNode {
        @Specialization
        static Object call(VirtualFrame frame, PPartial self, Object[] args, PKeyword[] keywords,
                        @Bind Node inliningTarget,
                        @Bind PythonLanguage language,
                        @Cached InlinedConditionProfile hasArgsProfile,
                        @Cached InlinedConditionProfile hasStoredKeywordsProfile,
                        @Cached InlinedConditionProfile hasKeywordsProfile,
                        @Cached HashingStorageLen lenNode,
                        @Cached HashingStorageCopy copyNode,
                        @Cached HashingStorageAddKeywords addKeywordsNode,
                        @Cached HashingStorageToKeywords toKeywords,
                        @Cached CallNode callNode) {
            Object[] callArgs = getNewPartialArgs(self, args, inliningTarget, hasArgsProfile);
            HashingStorage kwStorage = self.getKw().getDictStorage();
            if (hasStoredKeywordsProfile.profile(inliningTarget, lenNode.execute(inliningTarget, kwStorage) > 0)) {
                if (hasKeywordsProfile.profile(inliningTarget, keywords.length > 0)) {
                    PDict merged = PFactory.createDict(language, copyNode.execute(inliningTarget, kwStorage));
                    addKeywordsNode.execute(frame, inliningTarget, keywords, merged);
                    kwStorage = merged.getDictStorage();
                }
                keywords = toKeywords.execute(frame, inliningTarget, kwStorage);
            }
            return callNode.execute(frame, self.getFn(), callArgs, keywords);
        }
    }

    @Slot(value = SlotKind.tp_repr, isComplex = true)
    @GenerateNodeFactory
    abstract static class PartialReprNode extends PythonUnaryBuiltinNode {
        private static void reprArgs(VirtualFrame frame, Node inliningTarget, PPartial partial, TruffleStringBuilderUTF32 sb, PyObjectReprAsTruffleStringNode reprNode,
                        InlinedLoopConditionProfile loopProfile, TruffleStringBuilder.AppendStringNode appendStringNode) {
            Object[] args = partial.getArgs();
            loopProfile.profileCounted(inliningTarget, args.length);
            for (int i = 0; loopProfile.inject(inliningTarget, i < args.length); i++) {
                appendStringNode.execute(sb, T_COMMA_SPACE);
                appendStringNode.execute(sb, reprNode.execute(frame, inliningTarget, args[i]));
            }
            LoopNode.reportLoopCount(inliningTarget, args.length);
        }

        private static void reprKwArgs(VirtualFrame frame, Node inliningTarget, PPartial partial, TruffleStringBuilderUTF32 sb, PyObjectReprAsTruffleStringNode reprNode,
                        PyObjectStrAsTruffleStringNode strNode, HashingStorageGetIterator getHashingStorageIterator, HashingStorageIteratorNext hashingStorageIteratorNext,
                        HashingStorageIteratorKey hashingStorageIteratorKey, HashingStorageIteratorValue hashingStorageIteratorValue, AppendStringNode appendStringNode) {
            final PDict kwDict = partial.getKw();
            if (kwDict != null) {
                HashingStorage storage = kwDict.getDictStorage();
                HashingStorageIterator it = getHashingStorageIterator.execute(inliningTarget, storage);
                while (hashingStorageIteratorNext.execute(inliningTarget, storage, it)) {
                    Object key = hashingStorageIteratorKey.execute(inliningTarget, storage, it);
                    final Object value = hashingStorageIteratorValue.execute(inliningTarget, storage, it);
                    appendStringNode.execute(sb, T_COMMA_SPACE);
                    appendStringNode.execute(sb, strNode.execute(frame, inliningTarget, key));
                    appendStringNode.execute(sb, T_EQ);
                    appendStringNode.execute(sb, reprNode.execute(frame, inliningTarget, value));
                }
            }
        }

        @Specialization
        public static TruffleString repr(VirtualFrame frame, PPartial partial,
                        @Bind Node inliningTarget,
                        @Cached PyObjectStrAsTruffleStringNode strNode,
                        @Cached PyObjectReprAsTruffleStringNode functionReprNode,
                        @Cached PyObjectReprAsTruffleStringNode argsReprNode,
                        @Cached PyObjectReprAsTruffleStringNode kwArgsReprNode,
                        @Cached InlinedLoopConditionProfile argsLoopProfile,
                        @Cached GetClassNode getClassNode,
                        @Cached PyObjectGetAttr getAttrNode,
                        @Cached CastToTruffleStringNode castToStringNode,
                        @Cached HashingStorageGetIterator getHashingStorageIterator,
                        @Cached HashingStorageIteratorNext hashingStorageIteratorNext,
                        @Cached HashingStorageIteratorKey hashingStorageIteratorKey,
                        @Cached HashingStorageIteratorValue hashingStorageIteratorValue,
                        @Cached TruffleStringBuilder.AppendStringNode appendStringNode,
                        @Cached TruffleStringBuilder.ToStringNode toStringNode) {
            // CPython's partial_repr combines PyType_GetModuleName and PyType_GetQualName.
            Object type = getClassNode.execute(inliningTarget, partial);
            TruffleString module = castToStringNode.execute(inliningTarget, getAttrNode.execute(frame, inliningTarget, type, T___MODULE__));
            TruffleString qualName = castToStringNode.execute(inliningTarget, getAttrNode.execute(frame, inliningTarget, type, T___QUALNAME__));
            TruffleStringBuilderUTF32 nameBuilder = TruffleStringBuilder.createUTF32();
            appendStringNode.execute(nameBuilder, module);
            appendStringNode.execute(nameBuilder, T_DOT);
            appendStringNode.execute(nameBuilder, qualName);
            final TruffleString name = toStringNode.execute(nameBuilder);
            PythonContext ctxt = PythonContext.get(inliningTarget);
            if (!ctxt.reprEnter(partial)) {
                return T_ELLIPSIS;
            }
            try {
                TruffleStringBuilderUTF32 sb = TruffleStringBuilder.createUTF32();
                appendStringNode.execute(sb, name);
                appendStringNode.execute(sb, T_LPAREN);
                appendStringNode.execute(sb, functionReprNode.execute(frame, inliningTarget, partial.getFn()));
                reprArgs(frame, inliningTarget, partial, sb, argsReprNode, argsLoopProfile, appendStringNode);
                reprKwArgs(frame, inliningTarget, partial, sb, kwArgsReprNode, strNode,
                                getHashingStorageIterator, hashingStorageIteratorNext, hashingStorageIteratorKey,
                                hashingStorageIteratorValue, appendStringNode);
                appendStringNode.execute(sb, T_RPAREN);
                return toStringNode.execute(sb);
            } finally {
                ctxt.reprLeave(partial);
            }
        }
    }

    @Builtin(name = J___CLASS_GETITEM__, minNumOfPositionalArgs = 2, isClassmethod = true)
    @GenerateNodeFactory
    public abstract static class ClassGetItemNode extends PythonBinaryBuiltinNode {
        @Specialization
        static Object classGetItem(Object cls, Object key,
                        @Bind PythonLanguage language) {
            return PFactory.createGenericAlias(language, cls, key);
        }
    }
}
