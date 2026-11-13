/*
 * Copyright (c) 2019, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.objects.str;

import static com.oracle.graal.python.nodes.ErrorMessages.INVALID_SEQ_ITEM;
import static com.oracle.graal.python.nodes.PGuards.isBuiltinPString;
import static com.oracle.graal.python.nodes.StringLiterals.T_EMPTY_STRING;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.MemoryError;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.TypeError;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.ValueError;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.graal.python.util.PythonUtils.tsbCapacity;

import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.bytes.BytesUtils;
import com.oracle.graal.python.builtins.objects.cext.PythonNativeObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.CExtNodes.EnsurePythonObjectNode;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionInvoker;
import com.oracle.graal.python.builtins.objects.cext.capi.NativeCAPISymbol;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTiming;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.GraalPyUnicodeObjectUtil;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeCompanions;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.str.StringNodesFactory.CastToTruffleStringChecked0NodeGen;
import com.oracle.graal.python.builtins.objects.str.StringNodesFactory.IsInternedStringNodeGen;
import com.oracle.graal.python.builtins.objects.str.StringNodesFactory.StringMaterializeNodeGen;
import com.oracle.graal.python.lib.IteratorExhausted;
import com.oracle.graal.python.lib.PyIterNextNode;
import com.oracle.graal.python.lib.PyObjectGetIter;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.classes.IsSubtypeNode;
import com.oracle.graal.python.nodes.object.BuiltinClassProfiles.IsBuiltinObjectProfile;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.nodes.util.CannotCastException;
import com.oracle.graal.python.nodes.util.CastToJavaStringNode;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.runtime.IndirectCallData.BoundaryCallData;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.sequence.PSequence;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.util.OverflowException;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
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
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.TruffleObject;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleStringBuilder;
import com.oracle.truffle.api.strings.TruffleStringBuilderUTF32;
import com.oracle.truffle.api.strings.TruffleStringIterator;

public abstract class StringNodes {

    /**
     * TruffleString retains interop pointer objects, but not owners of raw long addresses. This
     * object retains the pinned data array directly. Off-heap buffers must instead be copied.
     * It is allocated only when materialization permits sharing, never by PyUnicode_New itself.
     */
    @ExportLibrary(InteropLibrary.class)
    static final class NativeUnicodeData implements TruffleObject {
        private final long pointer;
        // Retained solely to keep the backing storage alive for this pointer object's lifetime.
        @SuppressWarnings("unused") private final Object owner;

        NativeUnicodeData(long pointer, Object owner) {
            this.pointer = pointer;
            this.owner = owner;
        }

        @ExportMessage
        boolean isPointer() {
            return true;
        }

        @ExportMessage
        long asPointer() {
            return pointer;
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class StringMaterializeNode extends Node {

        public static TruffleString executeUncached(PString s) {
            CompilerAsserts.neverPartOfCompilation();
            return StringMaterializeNodeGen.getUncached().execute(null, s, false);
        }

        public final TruffleString execute(Node inliningTarget, PString materialize) {
            return execute(inliningTarget, materialize, false);
        }

        public abstract TruffleString execute(Node inliningTarget, PString materialize, boolean copyNativeData);

        @Specialization(guards = "x.isMaterialized()")
        static TruffleString doMaterialized(PString x, @SuppressWarnings("unused") boolean copyNativeData) {
            return x.getMaterialized();
        }

        @Specialization(guards = "!x.isMaterialized()")
        @InliningCutoff
        static TruffleString doNative(PString x, boolean copyNativeData,
                        @Cached TruffleString.FromNativePointerWithCompactionUTF32Node fromNativePointerNode) {
            assert x.isNative();
            assert !PythonOptions.detailedAssertionsEnabled() || PythonToNativeInternalNode.executeUncached(x, false) == x.getNativePointer();
            long ptr = HandlePointerConverter.pointerToStub(x.getNativePointer());
            long data = CStructAccess.readPtrField(ptr, CFields.GraalPyUnicodeObject__data);
            assert data != 0;
            long length = CStructAccess.readLongField(ptr, CFields.GraalPyUnicodeObject__length);
            int kind = GraalPyUnicodeObjectUtil.getKind(ptr);
            TruffleString.CompactionLevel compactionLevel = switch (kind) {
                case 1 -> TruffleString.CompactionLevel.S1;
                case 2 -> TruffleString.CompactionLevel.S2;
                case 4 -> TruffleString.CompactionLevel.S4;
                default -> throw CompilerDirectives.shouldNotReachHere();
            };
            int byteLength;
            try {
                byteLength = PInt.intValueExact(PythonUtils.multiplyExact(length, kind));
            } catch (OverflowException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
            Object owner = copyNativeData ? null : NativeCompanions.get().getUnicodeDataOwner(x);
            // A pinned array survives with its pointer owner. A PString does not prevent context
            // shutdown from freeing off-heap data, while this string may survive in a shared AST.
            copyNativeData |= !(owner instanceof long[]);
            Object pointer = copyNativeData ? data : new NativeUnicodeData(data, owner);
            TruffleString materialized = fromNativePointerNode.execute(pointer, 0, byteLength, compactionLevel, copyNativeData);
            if (materialized.isNative()) {
                NativeCompanions.get().prepareUnicodeDataView(x);
            }
            x.setMaterialized(materialized);
            return materialized;
        }
    }

    @GenerateUncached
    @ImportStatic(StringNodes.class)
    @GenerateInline(false)       // footprint reduction 40 -> 21
    public abstract static class StringLenNode extends PNodeWithContext {
        private static final CApiTiming C_API_TIMING = CApiTiming.create(true, NativeCAPISymbol.FUN_PY_UNICODE_GET_LENGTH);

        public abstract int execute(Object str);

        @Specialization
        static int doString(TruffleString str,
                        @Shared @Cached TruffleString.CodePointLengthNode codePointLengthNode) {
            return codePointLengthNode.execute(str, TS_ENCODING);
        }

        @Specialization
        static int doPString(PString x,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile isMaterializedProfile,
                        @Shared @Cached TruffleString.CodePointLengthNode codePointLengthNode) {
            if (isMaterializedProfile.profile(inliningTarget, x.isMaterialized())) {
                return doString(x.getMaterialized(), codePointLengthNode);
            }
            assert x.isNative();
            long ptr = HandlePointerConverter.pointerToStub(x.getNativePointer());
            try {
                return PInt.intValueExact(CStructAccess.readLongField(ptr, CFields.GraalPyUnicodeObject__length));
            } catch (OverflowException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }

        @Specialization
        @InliningCutoff
        static int doNativeObject(PythonNativeObject x,
                        @Bind Node inliningTarget,
                        @Cached GetClassNode getClassNode,
                        @Cached IsSubtypeNode isSubtypeNode,
                        @Cached PythonToNativeInternalNode toNativeNode,
                        @Cached PRaiseNode raiseNode) {
            if (isSubtypeNode.execute(getClassNode.execute(inliningTarget, x), PythonBuiltinClassType.PString)) {
                // read the native data
                assert EnsurePythonObjectNode.doesNotNeedPromotion(x);
                PythonContext context = PythonContext.get(inliningTarget);
                var callable = CApiContext.getNativeSymbol(inliningTarget, NativeCAPISymbol.FUN_PY_UNICODE_GET_LENGTH);
                long lresult = ExternalFunctionInvoker.invokePY_UNICODE_GET_LENGTH(null, C_API_TIMING, context.ensureNativeContext(),
                                BoundaryCallData.getUncached(),
                                context.getThreadState(context.getLanguage(inliningTarget)), callable,
                                toNativeNode.execute(inliningTarget, x));
                try {
                    return PInt.intValueExact(lresult);
                } catch (OverflowException e) {
                    throw CompilerDirectives.shouldNotReachHere(e);
                }
            }
            // the object's type is not a subclass of 'str'
            throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.BAD_ARG_TYPE_FOR_BUILTIN_OP);
        }

        @Specialization
        @InliningCutoff
        static int other(Object x,
                        @Bind Node inliningTarget,
                        @Cached CastToTruffleStringChecked2Node cast,
                        @Shared @Cached TruffleString.CodePointLengthNode codePointLengthNode) {
            TruffleString tstring = cast.cast(inliningTarget, x, ErrorMessages.DESCRIPTOR_REQUIRES_S_OBJ_RECEIVED_P, "str", x);
            return doString(tstring, codePointLengthNode);
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class CastToJavaStringCheckedNode extends PNodeWithContext {
        public final String cast(Node inliningTarget, Object object, TruffleString errMsgFormat, Object... errMsgArgs) {
            return executeInternal(inliningTarget, object, errMsgFormat, errMsgArgs);
        }

        protected abstract String executeInternal(Node inliningTarget, Object object, TruffleString errMsgFormat, Object[] errMsgArgs);

        @Specialization
        static String doConvert(TruffleString self, @SuppressWarnings("unused") TruffleString errMsgFormat, @SuppressWarnings("unused") Object[] errMsgArgs,
                        @Cached TruffleString.ToJavaStringNode toJavaStringNode) {
            return toJavaStringNode.execute(self);
        }

        @Specialization(guards = "!isTruffleString(self)")
        static String doConvert(Node inliningTarget, Object self, TruffleString errMsgFormat, Object[] errMsgArgs,
                        @Cached(inline = false) CastToJavaStringNode castToJavaStringNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                return castToJavaStringNode.execute(self);
            } catch (CannotCastException e) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, errMsgFormat, errMsgArgs);
            }
        }
    }

    // One variant per arity to avoid extra Object[] allocations
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class CastToTruffleStringChecked0Node extends PNodeWithContext {
        public static CastToTruffleStringChecked0Node getUncached() {
            return CastToTruffleStringChecked0NodeGen.getUncached();
        }

        public final TruffleString cast(Node inliningTarget, Object object, TruffleString errMsg) {
            return execute(inliningTarget, object, errMsg);
        }

        abstract TruffleString execute(Node inliningTarget, Object object, TruffleString errMsg);

        @SuppressWarnings("unused")
        @Specialization
        static TruffleString doTruffleString(TruffleString self, TruffleString errMsg) {
            return self;
        }

        @Specialization(guards = "!isTruffleString(self)")
        @InliningCutoff
        static TruffleString doConvert(Node inliningTarget, Object self, TruffleString errMsg,
                        @Cached CastToTruffleStringNode castToTruffleStringNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                return castToTruffleStringNode.execute(inliningTarget, self);
            } catch (CannotCastException e) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, errMsg);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class CastToTruffleStringChecked1Node extends PNodeWithContext {
        public final TruffleString cast(Node inliningTarget, Object object, TruffleString errMsgFormat, Object errMsgArg1) {
            return execute(inliningTarget, object, errMsgFormat, errMsgArg1);
        }

        abstract TruffleString execute(Node inliningTarget, Object object, TruffleString errMsgFormat, Object errMsgArg1);

        @SuppressWarnings("unused")
        @Specialization
        static TruffleString doTruffleString(TruffleString self, TruffleString errMsgFormat, Object errMsgArg1) {
            return self;
        }

        @Specialization(guards = "!isTruffleString(self)")
        @InliningCutoff
        static TruffleString doConvert(Node inliningTarget, Object self, TruffleString errMsgFormat, Object errMsgArg1,
                        @Cached CastToTruffleStringNode castToTruffleStringNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                return castToTruffleStringNode.execute(inliningTarget, self);
            } catch (CannotCastException e) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, errMsgFormat, errMsgArg1);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class CastToTruffleStringChecked2Node extends PNodeWithContext {
        public final TruffleString cast(Node inliningTarget, Object object, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2) {
            return execute(inliningTarget, object, errMsgFormat, errMsgArg1, errMsgArg2);
        }

        abstract TruffleString execute(Node inliningTarget, Object object, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2);

        @SuppressWarnings("unused")
        @Specialization
        static TruffleString doTruffleString(TruffleString self, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2) {
            return self;
        }

        @Specialization(guards = "!isTruffleString(self)")
        @InliningCutoff
        static TruffleString doConvert(Node inliningTarget, Object self, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2,
                        @Cached CastToTruffleStringNode castToTruffleStringNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                return castToTruffleStringNode.execute(inliningTarget, self);
            } catch (CannotCastException e) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, errMsgFormat, errMsgArg1, errMsgArg2);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class CastToTruffleStringChecked3Node extends PNodeWithContext {
        public final TruffleString cast(Node inliningTarget, Object object, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2, Object errMsgArg3) {
            return execute(inliningTarget, object, errMsgFormat, errMsgArg1, errMsgArg2, errMsgArg3);
        }

        abstract TruffleString execute(Node inliningTarget, Object object, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2, Object errMsgArg3);

        @SuppressWarnings("unused")
        @Specialization
        static TruffleString doTruffleString(TruffleString self, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2, Object errMsgArg3) {
            return self;
        }

        @Specialization(guards = "!isTruffleString(self)")
        @InliningCutoff
        static TruffleString doConvert(Node inliningTarget, Object self, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2, Object errMsgArg3,
                        @Cached CastToTruffleStringNode castToTruffleStringNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                return castToTruffleStringNode.execute(inliningTarget, self);
            } catch (CannotCastException e) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, errMsgFormat, errMsgArg1, errMsgArg2, errMsgArg3);
            }
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class CastToTruffleStringChecked4Node extends PNodeWithContext {
        public final TruffleString cast(Node inliningTarget, Object object, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2, Object errMsgArg3, Object errMsgArg4) {
            return execute(inliningTarget, object, errMsgFormat, errMsgArg1, errMsgArg2, errMsgArg3, errMsgArg4);
        }

        abstract TruffleString execute(Node inliningTarget, Object object, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2, Object errMsgArg3, Object errMsgArg4);

        @SuppressWarnings("unused")
        @Specialization
        static TruffleString doTruffleString(TruffleString self, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2, Object errMsgArg3, Object errMsgArg4) {
            return self;
        }

        @Specialization(guards = "!isTruffleString(self)")
        @InliningCutoff
        static TruffleString doConvert(Node inliningTarget, Object self, TruffleString errMsgFormat, Object errMsgArg1, Object errMsgArg2, Object errMsgArg3, Object errMsgArg4,
                        @Cached CastToTruffleStringNode castToTruffleStringNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                return castToTruffleStringNode.execute(inliningTarget, self);
            } catch (CannotCastException e) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, errMsgFormat, errMsgArg1, errMsgArg2, errMsgArg3, errMsgArg4);
            }
        }
    }

    @ImportStatic({PGuards.class, PythonOptions.class})
    @GenerateInline(false)       // footprint reduction 56 -> 37
    public abstract static class JoinInternalNode extends PNodeWithContext {
        public abstract TruffleString execute(VirtualFrame frame, TruffleString self, Object iterable);

        @Specialization
        static TruffleString doString(TruffleString self, TruffleString arg,
                        @Cached TruffleString.CreateCodePointIteratorNode createCodePointIteratorNode,
                        @Cached TruffleStringIterator.NextNode nextNode,
                        @Shared @Cached TruffleStringBuilder.AppendStringNode appendStringNode,
                        @Cached TruffleStringBuilder.AppendCodePointNode appendCodePointNode,
                        @Shared @Cached TruffleStringBuilder.ToStringNode toStringNode) {
            if (arg.isEmpty()) {
                return T_EMPTY_STRING;
            }
            TruffleStringBuilderUTF32 sb = TruffleStringBuilder.createUTF32();
            TruffleStringIterator it = createCodePointIteratorNode.execute(arg, TS_ENCODING);
            assert it.hasNext();
            appendCodePointNode.execute(sb, nextNode.execute(it, TS_ENCODING), 1, true);
            while (it.hasNext()) {
                appendStringNode.execute(sb, self);
                appendCodePointNode.execute(sb, nextNode.execute(it, TS_ENCODING), 1, true);
            }
            return toStringNode.execute(sb);
        }

        // This specialization is just for better interpreter performance.
        // IMPORTANT: only do this if the sequence is exactly list or tuple (not subclassed); for
        // semantics, see CPython's 'abstract.c' function 'PySequence_Fast'
        @Specialization(guards = "isExactlyListOrTuple(inliningTarget, getClassNode, sequence)", limit = "1")
        static TruffleString doPSequence(TruffleString self, PSequence sequence,
                        @Bind Node inliningTarget,
                        @SuppressWarnings("unused") @Cached GetClassNode getClassNode,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Cached InlinedConditionProfile isEmptyProfile,
                        @Cached InlinedConditionProfile isSingleItemProfile,
                        @Cached SequenceStorageNodes.GetItemNode getItemNode,
                        @Exclusive @Cached CastToTruffleStringNode castToStringNode,
                        @Exclusive @Cached PRaiseNode raise,
                        @Shared @Cached TruffleStringBuilder.AppendStringNode appendStringNode,
                        @Shared @Cached TruffleStringBuilder.ToStringNode toStringNode) {

            SequenceStorage storage = getSequenceStorageNode.execute(inliningTarget, sequence);
            int len = storage.length();

            // shortcut
            if (isEmptyProfile.profile(inliningTarget, len == 0)) {
                return T_EMPTY_STRING;
            }

            int i = 0;

            // manually peel first iteration
            Object item = getItemNode.execute(storage, i);
            try {
                // shortcut
                if (isSingleItemProfile.profile(inliningTarget, len == 1)) {
                    return castToStringNode.execute(inliningTarget, item);
                }
                TruffleStringBuilderUTF32 sb = TruffleStringBuilder.createUTF32();
                appendStringNode.execute(sb, castToStringNode.execute(inliningTarget, item));

                for (i = 1; i < len; i++) {
                    appendStringNode.execute(sb, self);
                    item = getItemNode.execute(storage, i);
                    appendStringNode.execute(sb, castToStringNode.execute(inliningTarget, item));
                }
                LoopNode.reportLoopCount(inliningTarget, len - 1);
                return toStringNode.execute(sb);
            } catch (OutOfMemoryError e) {
                throw raise.raise(inliningTarget, MemoryError);
            } catch (CannotCastException e) {
                throw raise.raise(inliningTarget, PythonBuiltinClassType.TypeError, INVALID_SEQ_ITEM, i, item);
            }
        }

        @Specialization
        static TruffleString doGeneric(VirtualFrame frame, TruffleString string, Object iterable,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached PRaiseNode raise,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode nextNode,
                        @Cached IsBuiltinObjectProfile errorProfile,
                        @Exclusive @Cached CastToTruffleStringNode castToStringNode,
                        @Shared @Cached TruffleStringBuilder.AppendStringNode appendStringNode,
                        @Shared @Cached TruffleStringBuilder.ToStringNode toStringNode) {
            Object iterator;
            try {
                iterator = getIter.execute(frame, inliningTarget, iterable);
            } catch (PException e) {
                e.expect(inliningTarget, PythonBuiltinClassType.TypeError, errorProfile);
                throw raise.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.CAN_ONLY_JOIN_ITERABLE);
            }
            try {
                TruffleStringBuilderUTF32 sb = TruffleStringBuilder.createUTF32();
                Object next;
                try {
                    next = nextNode.execute(frame, inliningTarget, iterator);
                } catch (IteratorExhausted e) {
                    return T_EMPTY_STRING;
                }
                appendStringNode.execute(sb, checkItem(inliningTarget, next, 0, castToStringNode, raise));
                int i = 1;
                while (true) {
                    Object value;
                    try {
                        value = nextNode.execute(frame, inliningTarget, iterator);
                    } catch (IteratorExhausted e) {
                        return toStringNode.execute(sb);
                    }
                    appendStringNode.execute(sb, string);
                    appendStringNode.execute(sb, checkItem(inliningTarget, value, i++, castToStringNode, raise));
                }
            } catch (OutOfMemoryError e) {
                throw raise.raise(inliningTarget, MemoryError);
            }
        }

        private static TruffleString checkItem(Node inliningTarget, Object item, int pos, CastToTruffleStringNode castNode, PRaiseNode raise) {
            try {
                return castNode.execute(inliningTarget, item);
            } catch (CannotCastException e) {
                throw raise.raise(inliningTarget, TypeError, INVALID_SEQ_ITEM, pos, item);
            }
        }

        static boolean isExactlyListOrTuple(Node inliningTarget, GetClassNode getClassNode, PSequence sequence) {
            Object clazz = getClassNode.execute(inliningTarget, sequence);
            return clazz == PythonBuiltinClassType.PList || clazz == PythonBuiltinClassType.PTuple;
        }
    }

    @ImportStatic(PGuards.class)
    @GenerateInline(false)       // footprint reduction 36 -> 17
    public abstract static class SpliceNode extends PNodeWithContext {

        public abstract void execute(TruffleStringBuilderUTF32 sb, Object translated);

        @Specialization(guards = "isNone(none)")
        @SuppressWarnings("unused")
        static void doNone(TruffleStringBuilderUTF32 sb, PNone none) {
        }

        @Specialization
        static void doInt(TruffleStringBuilderUTF32 sb, int translated,
                        @Bind Node inliningTarget,
                        @Shared("raise") @Cached PRaiseNode raise,
                        @Shared @Cached TruffleStringBuilder.AppendCodePointNode appendCodePointNode) {
            if (Character.isValidCodePoint(translated)) {
                appendCodePointNode.execute(sb, translated, 1, true);
            } else {
                throw raise.raise(inliningTarget, ValueError, ErrorMessages.INVALID_UNICODE_CODE_POINT);
            }
        }

        @Specialization
        static void doLong(TruffleStringBuilderUTF32 sb, long translated,
                        @Bind Node inliningTarget,
                        @Shared("raise") @Cached PRaiseNode raise,
                        @Shared @Cached TruffleStringBuilder.AppendCodePointNode appendCodePointNode) {
            try {
                doInt(sb, PInt.intValueExact(translated), inliningTarget, raise, appendCodePointNode);
            } catch (OverflowException e) {
                throw raiseError(inliningTarget, raise);
            }
        }

        @Specialization
        static void doPInt(TruffleStringBuilderUTF32 sb, PInt translated,
                        @Bind Node inliningTarget,
                        @Shared("raise") @Cached PRaiseNode raise,
                        @Shared @Cached TruffleStringBuilder.AppendCodePointNode appendCodePointNode) {
            try {
                doInt(sb, translated.intValueExact(), inliningTarget, raise, appendCodePointNode);
            } catch (OverflowException e) {
                throw raiseError(inliningTarget, raise);
            }
        }

        @Specialization
        static void doString(TruffleStringBuilderUTF32 sb, TruffleString translated,
                        @Shared @Cached TruffleStringBuilder.AppendStringNode appendStringNode) {
            appendStringNode.execute(sb, translated);
        }

        @Specialization(guards = {"!isInteger(translated)", "!isPInt(translated)", "!isNone(translated)"})
        static void doObject(TruffleStringBuilderUTF32 sb, Object translated,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached PRaiseNode raise,
                        @Cached CastToTruffleStringNode castToStringNode,
                        @Shared @Cached TruffleStringBuilder.AppendStringNode appendStringNode) {

            try {
                TruffleString translatedStr = castToStringNode.execute(inliningTarget, translated);
                doString(sb, translatedStr, appendStringNode);
            } catch (CannotCastException e) {
                throw raise.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.CHARACTER_MAPPING_MUST_RETURN_INT_NONE_OR_STR);
            }
        }

        private static PException raiseError(Node inliningTarget, PRaiseNode raise) {
            return raise.raise(inliningTarget, ValueError, ErrorMessages.CHARACTER_MAPPING_MUST_BE_IN_RANGE, PInt.toHexString(Character.MAX_CODE_POINT + 1));
        }
    }

    @ImportStatic(PGuards.class)
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class InternStringNode extends Node {
        public abstract Object execute(Node inliningTarget, Object string);

        public static Object executeUncached(Object string) {
            return StringNodesFactory.InternStringNodeGen.getUncached().execute(null, string);
        }

        @Specialization
        static TruffleString doString(TruffleString string) {
            return PythonUtils.internString(string);
        }

        @Specialization
        static PString doPString(PString string) {
            if (isBuiltinPString(string)) {
                string.intern();
                return string;
            }
            return null;
        }

        @Fallback
        static PString doOthers(@SuppressWarnings("unused") Object string) {
            return null;
        }
    }

    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    public abstract static class IsInternedStringNode extends Node {
        public abstract boolean execute(Node inliningTarget, Object string);

        public static boolean executeUncached(Object string) {
            return IsInternedStringNodeGen.getUncached().execute(null, string);
        }

        @Specialization
        static boolean doString(TruffleString string) {
            return PythonUtils.isInterned(string);
        }

        @Specialization
        static boolean doPString(PString string) {
            return isBuiltinPString(string) && string.isMaterialized() && PythonUtils.isInterned(string.getMaterialized());
        }

        @Fallback
        static boolean doOther(Object string) {
            return false;
        }
    }

    @GenerateUncached
    @GenerateInline(false)       // footprint reduction 52 -> 33
    public abstract static class StringReplaceNode extends Node {
        public abstract TruffleString execute(TruffleString str, TruffleString old, TruffleString with, int maxCount);

        @Specialization
        static TruffleString doReplace(TruffleString self, TruffleString old, TruffleString with, int maxCountArg,
                        @Bind Node inliningTarget,
                        @Cached TruffleString.CodePointLengthNode codePointLengthNode,
                        @Cached TruffleString.IndexOfStringNode indexOfStringNode,
                        @Cached TruffleString.SubstringNode substringNode,
                        @Cached TruffleString.CreateCodePointIteratorNode createCodePointIteratorNode,
                        @Cached TruffleStringIterator.NextNode nextNode,
                        @Cached TruffleStringBuilder.AppendStringNode appendStringNode,
                        @Cached TruffleStringBuilder.AppendCodePointNode appendCodePointNode,
                        @Cached TruffleStringBuilder.ToStringNode toStringNode) {
            int maxCount = maxCountArg < 0 ? Integer.MAX_VALUE : maxCountArg;
            if (maxCount == 0) {
                return self;
            }
            if (old.isEmpty()) {
                if (self.isEmpty() && maxCountArg >= 0) {
                    // corner case: "".replace("","x", <m>) returns "x" for m >=0
                    return with;
                }
                int selfLen = self.byteLength(TS_ENCODING);
                int selfCpLen = codePointLengthNode.execute(self, TS_ENCODING);
                TruffleStringBuilderUTF32 sb = TruffleStringBuilder.createUTF32(selfLen + with.byteLength(TS_ENCODING) * Math.min(maxCount, selfCpLen + 1));
                int replacements = 0;
                TruffleStringIterator it = createCodePointIteratorNode.execute(self, TS_ENCODING);
                int i = 0;
                try {
                    while (it.hasNext()) {
                        if (replacements++ >= maxCount) {
                            TruffleString rest = substringNode.execute(self, i, selfCpLen - i, TS_ENCODING, true);
                            appendStringNode.execute(sb, rest);
                            return toStringNode.execute(sb);
                        }
                        appendStringNode.execute(sb, with);
                        int codePoint = nextNode.execute(it, TS_ENCODING);
                        appendCodePointNode.execute(sb, codePoint, 1, true);
                        ++i;
                    }
                } finally {
                    LoopNode.reportLoopCount(inliningTarget, i);
                }
                if (replacements < maxCount) {
                    appendStringNode.execute(sb, with);
                }
                return toStringNode.execute(sb);
            } else {
                int selfCpLen = codePointLengthNode.execute(self, TS_ENCODING);
                int oldCpLen = codePointLengthNode.execute(old, TS_ENCODING);
                int idx = indexOfStringNode.execute(self, old, 0, selfCpLen, TS_ENCODING);
                if (idx < 0) {
                    return self;
                } else {
                    TruffleStringBuilderUTF32 sb = TruffleStringBuilder.createUTF32();
                    int start = 0;
                    int replacements = 0;
                    do {
                        TruffleString substr = substringNode.execute(self, start, idx - start, TS_ENCODING, true);
                        appendStringNode.execute(sb, substr);
                        appendStringNode.execute(sb, with);
                        start = idx + oldCpLen;
                        if (++replacements >= maxCount || start >= selfCpLen) {
                            break;
                        }
                        idx = indexOfStringNode.execute(self, old, start, selfCpLen, TS_ENCODING);
                    } while (idx >= 0);
                    LoopNode.reportLoopCount(inliningTarget, replacements);
                    TruffleString rest = substringNode.execute(self, start, selfCpLen - start, TS_ENCODING, true);
                    appendStringNode.execute(sb, rest);
                    return toStringNode.execute(sb);
                }
            }
        }

        public static StringReplaceNode getUncached() {
            return StringNodesFactory.StringReplaceNodeGen.getUncached();
        }
    }

    @GenerateUncached
    @GenerateInline(false)       // footprint reduction 44 -> 25
    public abstract static class StringReprNode extends Node {
        public abstract TruffleString execute(TruffleString self);

        @Specialization
        static TruffleString doString(TruffleString self,
                        @Bind Node inliningTarget,
                        @Cached TruffleString.CodePointLengthNode codePointLengthNode,
                        @Cached TruffleString.IndexOfCodePointNode indexOfCodePointNode,
                        @Cached TruffleString.CreateCodePointIteratorNode createCodePointIteratorNode,
                        @Cached TruffleStringIterator.NextNode nextNode,
                        @Cached TruffleStringBuilder.AppendCodePointNode appendCodePointNode,
                        @Cached TruffleStringBuilder.ToStringNode toStringNode) {
            int selfLen = codePointLengthNode.execute(self, TS_ENCODING);
            boolean hasSingleQuote = indexOfCodePointNode.execute(self, '\'', 0, selfLen, TS_ENCODING) >= 0;
            boolean hasDoubleQuote = indexOfCodePointNode.execute(self, '"', 0, selfLen, TS_ENCODING) >= 0;
            boolean useDoubleQuotes = hasSingleQuote && !hasDoubleQuote;

            TruffleStringBuilderUTF32 sb = TruffleStringBuilder.createUTF32(tsbCapacity(selfLen + 2));
            TruffleStringIterator it = createCodePointIteratorNode.execute(self, TS_ENCODING);
            byte[] buffer = new byte[12];
            appendCodePointNode.execute(sb, useDoubleQuotes ? '"' : '\'', 1, true);
            while (it.hasNext()) {
                int codepoint = nextNode.execute(it, TS_ENCODING);
                switch (codepoint) {
                    case '"':
                        if (useDoubleQuotes) {
                            appendCodePointNode.execute(sb, '\\', 1, true);
                        }
                        appendCodePointNode.execute(sb, '"', 1, true);
                        break;
                    case '\'':
                        if (!useDoubleQuotes) {
                            appendCodePointNode.execute(sb, '\\', 1, true);
                        }
                        appendCodePointNode.execute(sb, '\'', 1, true);
                        break;
                    case '\\':
                        appendCodePointNode.execute(sb, '\\', 1, true);
                        appendCodePointNode.execute(sb, '\\', 1, true);
                        break;
                    default:
                        if (StringUtils.isPrintable(codepoint)) {
                            appendCodePointNode.execute(sb, codepoint, 1, true);
                        } else {
                            int len = BytesUtils.unicodeEscape(codepoint, 0, buffer);
                            for (int i = 0; i < len; i++) {
                                appendCodePointNode.execute(sb, buffer[i], 1, true);
                            }
                        }
                        break;
                }
            }
            LoopNode.reportLoopCount(inliningTarget, selfLen);
            appendCodePointNode.execute(sb, (byte) (useDoubleQuotes ? '"' : '\''), 1, true);
            return toStringNode.execute(sb);
        }

        public static StringReprNode getUncached() {
            return StringNodesFactory.StringReprNodeGen.getUncached();
        }
    }
}
