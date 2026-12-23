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
package com.oracle.graal.python.nodes.function;

import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.graal.python.util.PythonUtils.toInternedTruffleStringArrayUncached;
import static com.oracle.graal.python.util.PythonUtils.toInternedTruffleStringUncached;
import static com.oracle.graal.python.util.PythonUtils.tsLiteral;

import java.util.ArrayList;
import java.util.Arrays;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionNodes.WrapperBase;
import com.oracle.graal.python.builtins.objects.function.Signature;
import com.oracle.graal.python.nodes.PRootNode;
import com.oracle.graal.python.nodes.argument.ReadArgumentNode;
import com.oracle.graal.python.nodes.argument.ReadIndexedArgumentNode;
import com.oracle.graal.python.nodes.argument.ReadVarArgsNode;
import com.oracle.graal.python.nodes.argument.ReadVarKeywordsNode;
import com.oracle.graal.python.nodes.function.builtins.BuiltinCallNode;
import com.oracle.graal.python.nodes.function.builtins.BuiltinCallNode.BuiltinAnyCallNode;
import com.oracle.graal.python.nodes.function.builtins.BuiltinCallNode.BuiltinBinaryCallNode;
import com.oracle.graal.python.nodes.function.builtins.BuiltinCallNode.BuiltinQuaternaryCallNode;
import com.oracle.graal.python.nodes.function.builtins.BuiltinCallNode.BuiltinTernaryCallNode;
import com.oracle.graal.python.nodes.function.builtins.BuiltinCallNode.BuiltinUnaryCallNode;
import com.oracle.graal.python.nodes.function.builtins.BuiltinCallNode.BuiltinVarArgsCallNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonQuaternaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonTernaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonVarargsBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.WrapTpNew;
import com.oracle.graal.python.nodes.function.builtins.WrapperDescrCall;
import com.oracle.graal.python.runtime.ExecutionContext.CalleeContext;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.RootNode;
import com.oracle.truffle.api.strings.TruffleString;

/**
 * CPython wraps built-in types' slots so the C can take the direct arguments. The slot wrappers for
 * binary and ternay functions (wrap_unaryfunc, wrap_binaryfunc_r, wrap_ternaryfunc,
 * wrap_ternaryfunc_r) extract the arguments using PyArg_UnpackTuple. For the reverse operations,
 * they also swap arguments appropriately, so that in C they can use one function to implement both
 * the operation and its reverse.
 *
 * This BuiltinFunctionRootNode similarly maps from an argument array to the signature of the Java
 * execute method we want and cares about swapping arguments back if needed.
 */
public final class BuiltinFunctionRootNode extends PRootNode {
    public static final TruffleString T_DOLLAR_SELF = tsLiteral("$self");
    public static final TruffleString T_DOLLAR_DECL_TYPE = tsLiteral("$decl_type");
    private static final TruffleString T_DOLLAR_CLS = tsLiteral("$cls");

    private final Signature signature;
    private final Builtin builtin;
    private final String name;
    private final NodeFactory<? extends PythonBuiltinBaseNode> factory;
    private final boolean declaresExplicitSelf;
    @Child private BuiltinCallNode body;
    @Child private CalleeContext calleeContext = CalleeContext.create();
    private final PythonBuiltinClassType wrapsSlotForClass;
    private final boolean isCaptureForTraces;

    public BuiltinFunctionRootNode(PythonLanguage language, Signature signature, Builtin builtin, NodeFactory<? extends PythonBuiltinBaseNode> factory, boolean declaresExplicitSelf,
                    PythonBuiltinClassType wrapsSlotForClass) {
        super(language);
        CompilerAsserts.neverPartOfCompilation();
        this.signature = signature;
        this.builtin = builtin;
        this.name = builtin.name();
        this.factory = factory;
        this.declaresExplicitSelf = declaresExplicitSelf;
        this.wrapsSlotForClass = wrapsSlotForClass;
        this.isCaptureForTraces = WrapperBase.class.isAssignableFrom(factory.getNodeClass());
        if (builtin.callerFlags() != 0) {
            updateCallerFlags(builtin.callerFlags());
        }
    }

    public BuiltinFunctionRootNode(PythonLanguage language, Builtin builtin, NodeFactory<? extends PythonBuiltinBaseNode> factory, boolean declaresExplicitSelf) {
        this(language, createSignature(factory, builtin, declaresExplicitSelf, false), builtin, factory, declaresExplicitSelf, null);
    }

    public BuiltinFunctionRootNode(PythonLanguage language, Builtin builtin, NodeFactory<? extends PythonBuiltinBaseNode> factory, boolean declaresExplicitSelf,
                    PythonBuiltinClassType wrapsSlotForClass) {
        this(language, createSignature(factory, builtin, declaresExplicitSelf, false), builtin, factory, declaresExplicitSelf, wrapsSlotForClass);
    }

    /**
     * Should return a signature compatible with {@link #createArgumentsList(Builtin, boolean)}
     */
    public static Signature createSignature(NodeFactory<? extends PythonBuiltinBaseNode> factory, Builtin builtin, boolean declaresExplicitSelf, boolean constructsClass) {
        TruffleString[] parameterNames = toInternedTruffleStringArrayUncached(builtin.parameterNames());
        int maxNumPosArgs = Math.max(builtin.minNumOfPositionalArgs(), parameterNames.length);

        if (builtin.maxNumOfPositionalArgs() >= 0) {
            maxNumPosArgs = builtin.maxNumOfPositionalArgs();
            assert parameterNames.length == 0 : "either give all parameter names explicitly, or define the max number: " + builtin.name() + " - " + String.join(",", builtin.parameterNames()) +
                            " vs " + builtin.maxNumOfPositionalArgs() + " - " + factory.toString();
        }

        assert validateBuiltin(factory, builtin);

        if (constructsClass && maxNumPosArgs == 0) {
            // we have this convention to always declare the cls argument without setting the num
            // args
            maxNumPosArgs = 1;
        }
        int posOnlyArgs = builtin.numOfPositionalOnlyArgs();
        if (parameterNames.length == 0) {
            // Unnamed arguments shall be positional-only
            posOnlyArgs = maxNumPosArgs;
        } else if (declaresExplicitSelf && !builtin.isStaticmethod()) {
            // The receiver is positional-only even when it has a parameter name.
            posOnlyArgs = Math.max(1, posOnlyArgs);
        }
        if (!declaresExplicitSelf) {
            // if we don't take the explicit self, we still need to accept it by signature
            maxNumPosArgs++;
            posOnlyArgs++;
        }

        if (maxNumPosArgs > 0) {
            if (parameterNames.length == 0) {
                // PythonLanguage.getLogger().log(Level.FINEST, "missing parameter names for builtin
                // " + factory);
                parameterNames = new TruffleString[maxNumPosArgs];
                int i = 0;
                if (constructsClass) {
                    parameterNames[i++] = T_DOLLAR_CLS;
                } else {
                    parameterNames[i++] = T_DOLLAR_SELF;
                }
                for (int p = 'a'; i < parameterNames.length; i++, p++) {
                    parameterNames[i] = TruffleString.fromCodePointUncached(p, TS_ENCODING);
                }
            } else {
                if (declaresExplicitSelf) {
                    assert parameterNames.length == maxNumPosArgs : "not enough parameter ids on " + factory;
                } else {
                    // we don't declare the "self" as a parameter id unless it's explicit
                    assert parameterNames.length + 1 == maxNumPosArgs : "not enough parameter ids on " + factory;
                    parameterNames = Arrays.copyOf(parameterNames, parameterNames.length + 1);
                    PythonUtils.arraycopy(parameterNames, 0, parameterNames, 1, parameterNames.length - 1);
                    parameterNames[0] = constructsClass ? T_DOLLAR_DECL_TYPE : T_DOLLAR_SELF;
                }
                for (TruffleString name : parameterNames) {
                    assert !name.isEmpty() : "empty parameter name not allowed on " + factory;
                }
            }
        }
        assert canUseSpecialBuiltinNode(builtin) || !usesSpecialBuiltinNode(factory.getNodeClass()) : factory.getNodeClass().getName() +
                        " must not use PythonUnary/Binary/Ternary/QuaternaryBultinNode";
        return new Signature(posOnlyArgs, builtin.takesVarKeywordArgs(), builtin.takesVarArgs() ? parameterNames.length : -1,
                        parameterNames, toInternedTruffleStringArrayUncached(builtin.keywordOnlyNames()), false, toInternedTruffleStringUncached(builtin.raiseErrorName()));
    }

    private static boolean validateBuiltin(NodeFactory<? extends PythonBuiltinBaseNode> factory, Builtin builtin) {
        Class<? extends PythonBuiltinBaseNode> nodeClass = factory.getNodeClass();
        if (PythonUnaryBuiltinNode.class.isAssignableFrom(nodeClass)) {
            validateBuiltinForArity(builtin, nodeClass, 1);
        } else if (PythonBinaryBuiltinNode.class.isAssignableFrom(nodeClass)) {
            validateBuiltinForArity(builtin, nodeClass, 2);
        } else if (PythonTernaryBuiltinNode.class.isAssignableFrom(nodeClass)) {
            validateBuiltinForArity(builtin, nodeClass, 3);
        } else if (PythonQuaternaryBuiltinNode.class.isAssignableFrom(nodeClass)) {
            validateBuiltinForArity(builtin, nodeClass, 4);
        } else if (PythonVarargsBuiltinNode.class.isAssignableFrom(nodeClass)) {
            assert builtin.takesVarArgs() : "PythonVararagsBuiltin subclass must take varargs, builtin " + nodeClass.getName();
            assert builtin.takesVarKeywordArgs() : "PythonVararagsBuiltin subclass must take varkwargs, builtin " + nodeClass.getName();
            assert builtin.minNumOfPositionalArgs() != 0 || builtin.maxNumOfPositionalArgs() != -1 || builtin.numOfPositionalOnlyArgs() != 0 || builtin.parameterNames().length > 0 ||
                            builtin.keywordOnlyNames().length > 0 : "PythonVararagsBuiltin subclass must not define any parameters on the @Builtin annotation, it must do all parameter parsing and validation themselves, builtin" +
                                            nodeClass.getName();
        }
        return true;
    }

    private static void validateBuiltinForArity(Builtin builtin, Class<? extends PythonBuiltinBaseNode> nodeClass, int arity) {
        int minNumPosArgs = builtin.minNumOfPositionalArgs();
        int maxNumPosArgs = builtin.maxNumOfPositionalArgs();
        if (builtin.parameterNames().length > 0) {
            maxNumPosArgs = builtin.parameterNames().length;
        } else if (maxNumPosArgs == -1) {
            maxNumPosArgs = minNumPosArgs;
        }
        assert minNumPosArgs <= arity && minNumPosArgs <= maxNumPosArgs : "Invalid number of min arguments for a n-ary builtin " + nodeClass.getName();
        assert maxNumPosArgs + builtin.keywordOnlyNames().length == arity : "Invalid number of max arguments for a n-ary builtin " + nodeClass.getName();
        assert !builtin.takesVarArgs() && !builtin.takesVarKeywordArgs() : "Invalid varargs declaration for a n-ary builtin " + nodeClass.getName();
    }

    // Nodes for specific number of args n=1..4 (PythonUnaryBultinNode..PythonQuaternaryBultinNode)
    // can only be used by builtins with up to n positional arguments (without varargs/kwargs).
    // (Note that this does not apply to PythonVarargsBuiltinNode which can be used with
    // varargs/kwargs builtins.)
    private static boolean canUseSpecialBuiltinNode(Builtin builtin) {
        return !builtin.takesVarArgs() && !builtin.takesVarKeywordArgs();
    }

    private static boolean usesSpecialBuiltinNode(Class<? extends PythonBuiltinBaseNode> clazz) {
        return PythonUnaryBuiltinNode.class.isAssignableFrom(clazz) || PythonBinaryBuiltinNode.class.isAssignableFrom(clazz) || PythonTernaryBuiltinNode.class.isAssignableFrom(clazz) ||
                        PythonQuaternaryBuiltinNode.class.isAssignableFrom(clazz);
    }

    /**
     * Must return argument reads compatible with
     * {@link #createSignature(NodeFactory, Builtin, boolean, boolean)}
     */
    private static ReadArgumentNode[] createArgumentsList(Builtin builtin, boolean needsExplicitSelf) {
        ArrayList<ReadArgumentNode> args = new ArrayList<>();

        String[] parameterNames = builtin.parameterNames();
        int maxNumPosArgs = Math.max(builtin.minNumOfPositionalArgs(), parameterNames.length);

        if (builtin.maxNumOfPositionalArgs() >= 0) {
            maxNumPosArgs = builtin.maxNumOfPositionalArgs();
            assert parameterNames.length == 0 : "either give all parameter names explicitly, or define the max number: " + builtin.name();
        }

        // if we don't declare the explicit self, we just ignore it
        int skip = needsExplicitSelf ? 0 : 1;
        int keywordCount = builtin.keywordOnlyNames().length;

        // read those arguments that only come positionally
        for (int i = 0; i < maxNumPosArgs; i++) {
            args.add(ReadIndexedArgumentNode.create(i + skip));
        }

        // read splat args if any
        int varArgsIndex = skip + maxNumPosArgs + keywordCount;
        if (builtin.takesVarArgs()) {
            args.add(ReadVarArgsNode.create(varArgsIndex++));
        }

        for (int i = 0; i < keywordCount; i++) {
            args.add(ReadIndexedArgumentNode.create(i + maxNumPosArgs + skip));
        }

        if (builtin.takesVarKeywordArgs()) {
            args.add(ReadVarKeywordsNode.create(varArgsIndex));
        }

        return args.toArray(new ReadArgumentNode[args.size()]);
    }

    @Override
    public boolean isCloningAllowed() {
        return true;
    }

    @Override
    public boolean isCaptureFramesForTrace(boolean compiledFrame) {
        return isCaptureForTraces;
    }

    @Override
    public boolean isInternal() {
        return true;
    }

    @Override
    public boolean setsUpCalleeContext() {
        return true;
    }

    @Override
    public Object execute(VirtualFrame frame) {
        if (body == null) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            body = insert(initializeBody());
        }
        calleeContext.enter(frame, this);
        try {
            return body.execute(frame);
        } finally {
            calleeContext.exit(frame, this);
        }
    }

    @InliningCutoff
    private BuiltinCallNode initializeBody() {
        BuiltinCallNode newBody;
        if (PythonBuiltinNode.class.isAssignableFrom(factory.getNodeClass())) {
            ReadArgumentNode[] argumentsList = createArgumentsList(builtin, declaresExplicitSelf);
            newBody = new BuiltinAnyCallNode((PythonBuiltinNode) factory.createNode((Object) argumentsList));
        } else if (PythonBuiltinFrameArgsNode.class.isAssignableFrom(factory.getNodeClass())) {
            newBody = new BuiltinAnyCallNode((PythonBuiltinFrameArgsNode) factory.createNode());
        } else {
            ReadArgumentNode[] argumentsList = createArgumentsList(builtin, declaresExplicitSelf);
            PythonBuiltinBaseNode node = factory.createNode();
            if (node instanceof PythonUnaryBuiltinNode) {
                assert argumentsList.length == 1 : "mismatch in number of arguments for " + node.getClass().getName() + ", expected 1, got " + argumentsList.length;
                newBody = new BuiltinUnaryCallNode((PythonUnaryBuiltinNode) node, argumentsList[0]);
            } else if (node instanceof PythonBinaryBuiltinNode) {
                assert argumentsList.length == 2 : "mismatch in number of arguments for " + node.getClass().getName() + ", expected 2, got " + argumentsList.length;
                newBody = new BuiltinBinaryCallNode((PythonBinaryBuiltinNode) node, argumentsList[0], argumentsList[1]);
            } else if (node instanceof PythonTernaryBuiltinNode) {
                assert argumentsList.length == 3 : "mismatch in number of arguments for " + node.getClass().getName() + ", expected 3, got " + argumentsList.length;
                newBody = new BuiltinTernaryCallNode((PythonTernaryBuiltinNode) node, argumentsList[0], argumentsList[1], argumentsList[2]);
            } else if (node instanceof PythonQuaternaryBuiltinNode) {
                assert argumentsList.length == 4 : "mismatch in number of arguments for " + node.getClass().getName() + ", expected 4, got " + argumentsList.length;
                newBody = new BuiltinQuaternaryCallNode((PythonQuaternaryBuiltinNode) node, argumentsList[0], argumentsList[1], argumentsList[2], argumentsList[3]);
            } else if (node instanceof PythonVarargsBuiltinNode) {
                assert argumentsList.length == 3 : "mismatch in number of arguments for " + node.getClass().getName() + ", expected 3, got " + argumentsList.length;
                assert argumentsList[0] != null && argumentsList[1] != null && argumentsList[2] != null;
                newBody = new BuiltinVarArgsCallNode((PythonVarargsBuiltinNode) node, argumentsList[0], argumentsList[1], argumentsList[2]);
            } else {
                throw new RuntimeException("unexpected builtin node type: " + node.getClass());
            }
        }

        if (wrapsSlotForClass != null) {
            if (declaresExplicitSelf) {
                return new WrapperDescrCall(newBody, name, wrapsSlotForClass);
            } else {
                return new WrapTpNew(newBody, wrapsSlotForClass);
            }
        }
        return newBody;
    }

    public String getFunctionName() {
        return name;
    }

    public NodeFactory<? extends PythonBuiltinBaseNode> getFactory() {
        return factory;
    }

    public Builtin getBuiltin() {
        return builtin;
    }

    @Override
    public String toString() {
        CompilerAsserts.neverPartOfCompilation();
        Class<?> clazz = factory.getNodeClass().getEnclosingClass();
        String context = clazz == null ? "" : clazz.getSimpleName() + ".";
        return "<builtin function " + context + name + " at " + Integer.toHexString(hashCode()) + ">";
    }

    @Override
    public String getName() {
        return name;
    }

    public boolean declaresExplicitSelf() {
        return declaresExplicitSelf;
    }

    @Override
    public Signature getSignature() {
        return signature;
    }

    @Override
    public boolean isPythonInternal() {
        return true;
    }

    @Override
    protected boolean isCloneUninitializedSupported() {
        return true;
    }

    @Override
    protected RootNode cloneUninitialized() {
        return new BuiltinFunctionRootNode(getLanguage(PythonLanguage.class), signature, builtin, factory, declaresExplicitSelf, wrapsSlotForClass);
    }
}
