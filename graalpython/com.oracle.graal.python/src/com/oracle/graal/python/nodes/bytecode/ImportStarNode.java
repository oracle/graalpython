/*
 * Copyright (c) 2017, 2026, Oracle and/or its affiliates.
 * Copyright (c) 2013, Regents of the University of California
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
package com.oracle.graal.python.nodes.bytecode;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.ImportError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.TypeError;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___ALL__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___DICT__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T_KEYS;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.graal.python.util.PythonUtils.tsArray;

import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.function.PArguments;
import com.oracle.graal.python.lib.IteratorExhausted;
import com.oracle.graal.python.lib.PyIterNextNode;
import com.oracle.graal.python.lib.PyObjectCallMethodObjArgs;
import com.oracle.graal.python.lib.PyObjectGetAttr;
import com.oracle.graal.python.lib.PyObjectGetItem;
import com.oracle.graal.python.lib.PyObjectGetIter;
import com.oracle.graal.python.lib.PyObjectLookupAttr;
import com.oracle.graal.python.lib.PyObjectSetItem;
import com.oracle.graal.python.lib.PyObjectSizeNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.builtins.ListNodes.FastConstructListNode;
import com.oracle.graal.python.nodes.interop.PForeignToPTypeNode;
import com.oracle.graal.python.nodes.statement.AbstractImportNode;
import com.oracle.graal.python.nodes.util.CannotCastException;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.CompilationFinal;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.InvalidArrayIndexException;
import com.oracle.truffle.api.interop.UnknownIdentifierException;
import com.oracle.truffle.api.interop.UnsupportedMessageException;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

@GenerateUncached
@GenerateInline(false) // used in BCI root node
public abstract class ImportStarNode extends AbstractImportNode {
    @CompilationFinal(dimensions = 1) private static final TruffleString[] T_IMPORT_ALL = tsArray("*");

    public abstract void execute(VirtualFrame frame, TruffleString moduleName, int level);

    @Specialization
    void doImport(VirtualFrame frame, TruffleString moduleName, int level,
                    @Bind Node inliningTarget,
                    @CachedLibrary(limit = "1") InteropLibrary interopLib,
                    @Cached ImportName importNameNode,
                    @Cached PyObjectSetItem setItemNode,
                    @Cached PyObjectLookupAttr lookupAttrNode,
                    @Cached PyObjectCallMethodObjArgs callMethodNode,
                    @Cached FastConstructListNode materializeKeysNode,
                    @Cached PyObjectGetAttr getAttrNode,
                    @Cached PyObjectGetIter getIterNode,
                    @Cached PyIterNextNode nextNode,
                    @Cached PyObjectSizeNode sizeNode,
                    @Cached PyObjectGetItem getItemNode,
                    @Cached InlinedConditionProfile javaImport,
                    @Cached CastToTruffleStringNode castToTruffleStringNode,
                    @Cached TruffleString.CodePointLengthNode codePointLengthNode,
                    @Cached TruffleString.CodePointAtIndexUTF32Node codePointAtIndexNode) {
        Object importedModule = importModule(frame, moduleName, PArguments.getGlobals(frame), T_IMPORT_ALL, level, importNameNode);
        Object locals = PArguments.getSpecialArgument(frame);
        if (locals == null) {
            locals = PArguments.getGlobals(frame);
        }

        if (javaImport.profile(inliningTarget, emulateJython() && interopLib.isHostObject(importedModule))) {
            try {
                Object hostAttrs = interopLib.getMembers(importedModule, true);
                long len = interopLib.getArraySize(hostAttrs);
                for (long i = 0; i < len; i++) {
                    // interop protocol guarantees these are strings
                    String attrName = interopLib.asString(interopLib.readArrayElement(hostAttrs, i));
                    Object attr = interopLib.readMember(importedModule, attrName);
                    attr = PForeignToPTypeNode.getUncached().executeConvert(attr);
                    TruffleString name = TruffleString.fromJavaStringUncached(attrName, TS_ENCODING);
                    setItemNode.execute(frame, inliningTarget, locals, name, attr);
                }
                LoopNode.reportLoopCount(inliningTarget, (int) Math.min(Integer.MAX_VALUE, Math.max(0L, len)));
            } catch (UnknownIdentifierException | UnsupportedMessageException | InvalidArrayIndexException e) {
                CompilerDirectives.transferToInterpreterAndInvalidate();
                throw new IllegalStateException(e);
            }
        } else {
            Object attrAll = lookupAttrNode.execute(frame, inliningTarget, importedModule, T___ALL__);
            if (attrAll != PNone.NO_VALUE) {
                int n = sizeNode.execute(frame, inliningTarget, attrAll);
                try {
                    for (int i = 0; i < n; i++) {
                        Object attrName = getItemNode.execute(frame, inliningTarget, attrAll, i);
                        writeAttributeToLocals(frame, inliningTarget, moduleName, importedModule, locals, attrName, true, castToTruffleStringNode, codePointLengthNode,
                                        codePointAtIndexNode, getAttrNode, setItemNode);
                    }
                } finally {
                    LoopNode.reportLoopCount(inliningTarget, n);
                }
            } else {
                Object dict = lookupAttrNode.execute(frame, inliningTarget, importedModule, T___DICT__);
                if (dict == PNone.NO_VALUE) {
                    throw PRaiseNode.raiseStatic(this, ImportError, ErrorMessages.IMPORT_STAR_NO_DICT_OR_ALL);
                }
                Object keys = callMethodNode.execute(frame, inliningTarget, dict, T_KEYS);
                // Like PyMapping_Keys, consume the keys before reading any exported attributes.
                keys = materializeKeysNode.execute(frame, inliningTarget, keys);
                Object keysIterator = getIterNode.execute(frame, inliningTarget, keys);
                while (true) {
                    Object key;
                    try {
                        key = nextNode.execute(frame, inliningTarget, keysIterator);
                    } catch (IteratorExhausted e) {
                        break;
                    }
                    writeAttributeToLocals(frame, inliningTarget, moduleName, importedModule, locals, key, false, castToTruffleStringNode, codePointLengthNode,
                                    codePointAtIndexNode, getAttrNode, setItemNode);
                }
            }
        }
    }

    private void writeAttributeToLocals(VirtualFrame frame, Node inliningTarget, TruffleString moduleName, Object importedModule, Object locals, Object attrName, boolean fromAll,
                    CastToTruffleStringNode castToTruffleStringNode, TruffleString.CodePointLengthNode cpLenNode, TruffleString.CodePointAtIndexUTF32Node cpAtIndexNode, PyObjectGetAttr getAttr,
                    PyObjectSetItem dictWriteNode) {
        try {
            TruffleString name = castToTruffleStringNode.execute(inliningTarget, attrName);
            /*
             * skip attributes with leading '_' if there was no '__all__' attribute (see 'ceval.c:
             * import_all_from')
             */
            if (fromAll || !startsWithUnderscore(name, cpLenNode, cpAtIndexNode)) {
                Object moduleAttr = getAttr.execute(frame, inliningTarget, importedModule, name);
                dictWriteNode.execute(frame, inliningTarget, locals, name, moduleAttr);
            }
        } catch (CannotCastException cce) {
            TruffleString format = fromAll ? ErrorMessages.ITEM_IN_S_MUST_BE_STRING : ErrorMessages.KEY_IN_S_MUST_BE_STRING;
            throw PRaiseNode.raiseStatic(this, TypeError, format, moduleName, fromAll ? T___ALL__ : T___DICT__, attrName);
        }
    }

    private static boolean startsWithUnderscore(TruffleString s, TruffleString.CodePointLengthNode cpLenNode, TruffleString.CodePointAtIndexUTF32Node cpAtIndexNode) {
        return cpLenNode.execute(s, TS_ENCODING) > 0 && cpAtIndexNode.execute(s, 0) == '_';
    }

    public static ImportStarNode create() {
        return ImportStarNodeGen.create();
    }

    public static ImportStarNode getUncached() {
        return ImportStarNodeGen.getUncached();
    }
}
