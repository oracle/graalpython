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
package com.oracle.graal.python.nodes.call.special;

import com.oracle.graal.python.builtins.objects.function.PArguments;
import com.oracle.graal.python.builtins.objects.function.PBuiltinFunction;
import com.oracle.graal.python.builtins.objects.function.PFunction;
import com.oracle.graal.python.builtins.objects.function.PKeyword;
import com.oracle.graal.python.builtins.objects.method.PBuiltinMethod;
import com.oracle.graal.python.builtins.objects.method.PMethod;
import com.oracle.graal.python.nodes.call.BoundDescriptor;
import com.oracle.graal.python.nodes.call.CallDispatchers;
import com.oracle.graal.python.nodes.call.CallDispatchers.FunctionDirectInvokeNode;
import com.oracle.graal.python.nodes.call.CallNode;
import com.oracle.graal.python.nodes.function.BuiltinFunctionRootNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.bytecode.ForceQuickening;
import com.oracle.truffle.api.bytecode.OperationProxy.Proxyable;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.ReportPolymorphism.Megamorphic;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.DirectCallNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;

@GenerateUncached
@GenerateInline(false)
@ImportStatic(CallDispatchers.class)
@Proxyable(allowUncached = true, storeBytecodeIndex = true)
public abstract class CallTernaryMethodNode extends AbstractCallMethodNode {
    @NeverDefault
    public static CallTernaryMethodNode create() {
        return CallTernaryMethodNodeGen.create();
    }

    public static CallTernaryMethodNode getUncached() {
        return CallTernaryMethodNodeGen.getUncached();
    }

    public abstract Object execute(Frame frame, Object callable, Object arg1, Object arg2, Object arg3);

    @ForceQuickening
    @Specialization(guards = {"isSingleContext()", "cachedFunc != null", "isSameObject(func, cachedFunc)", "builtinNode != null"}, limit = "getCallSiteInlineCacheMaxDepth()")
    public static Object doBuiltinFunctionCached(VirtualFrame frame, @SuppressWarnings("unused") Object func, Object arg1, Object arg2, Object arg3,
                    @SuppressWarnings("unused") @Cached("asPBuiltinFunctionOrNull(func)") PBuiltinFunction cachedFunc,
                    @Cached("getBuiltin(frame, cachedFunc, 3, $node)") PythonBuiltinBaseNode builtinNode) {
        return callTernaryBuiltin(frame, builtinNode, arg1, arg2, arg3);
    }

    @Specialization(guards = {"func.getFunctionRootNode() == rootNode", "builtinNode != null"}, //
                    limit = "getCallSiteInlineCacheMaxDepth()")
    public static Object doBuiltinFunctionCtCached(VirtualFrame frame, @SuppressWarnings("unused") PBuiltinFunction func, Object arg1, Object arg2, Object arg3,
                    @SuppressWarnings("unused") @Cached(value = "func.getFunctionRootNode()", adopt = false) BuiltinFunctionRootNode rootNode,
                    @Cached("getBuiltin(frame, func, 3, $node)") PythonBuiltinBaseNode builtinNode) {
        return callTernaryBuiltin(frame, builtinNode, arg1, arg2, arg3);
    }

    @Specialization(guards = {"isSingleContext()", "cachedFunc != null", "isSameObject(func, cachedFunc)", "builtinNode != null", "!takesSelfArg"}, limit = "getCallSiteInlineCacheMaxDepth()")
    public static Object doBuiltinMethodCached(VirtualFrame frame, @SuppressWarnings("unused") Object func, Object arg1, Object arg2, Object arg3,
                    @SuppressWarnings("unused") @Cached("asPBuiltinMethodOrNull(func)") PBuiltinMethod cachedFunc,
                    @SuppressWarnings("unused") @Cached("takesSelfArg(cachedFunc)") boolean takesSelfArg,
                    @Cached("getBuiltin(frame, cachedFunc.getBuiltinFunction(), 3, $node)") PythonBuiltinBaseNode builtinNode) {
        return callTernaryBuiltin(frame, builtinNode, arg1, arg2, arg3);
    }

    @Specialization(guards = {"builtinNode != null", "func.getBuiltinFunction().getFunctionRootNode() == rootNode", "!takesSelfArg"}, limit = "getCallSiteInlineCacheMaxDepth()")
    public static Object doBuiltinMethodCtCached(VirtualFrame frame, @SuppressWarnings("unused") PBuiltinMethod func, Object arg1, Object arg2, Object arg3,
                    @SuppressWarnings("unused") @Cached(value = "func.getBuiltinFunction().getFunctionRootNode()", adopt = false) BuiltinFunctionRootNode rootNode,
                    @SuppressWarnings("unused") @Cached("takesSelfArg(func)") boolean takesSelfArg,
                    @Cached("getBuiltin(frame, func.getBuiltinFunction(), 3, $node)") PythonBuiltinBaseNode builtinNode) {
        return callTernaryBuiltin(frame, builtinNode, arg1, arg2, arg3);
    }

    @Specialization(guards = {"isSingleContext()", "cachedFunc != null", "isSameObject(func, cachedFunc)", "builtinNode != null", "takesSelfArg"}, limit = "getCallSiteInlineCacheMaxDepth()")
    public static Object callSelfMethodSingleContext(VirtualFrame frame, @SuppressWarnings("unused") Object func, Object arg1, Object arg2, Object arg3,
                    @SuppressWarnings("unused") @Cached(value = "asPBuiltinMethodOrNull(func)", weak = true) PBuiltinMethod cachedFunc,
                    @SuppressWarnings("unused") @Cached("takesSelfArg(cachedFunc)") boolean takesSelfArg,
                    @Cached("getBuiltin(frame, cachedFunc.getBuiltinFunction(), 4, $node)") PythonBuiltinBaseNode builtinNode) {
        return callQuaternaryBuiltin(frame, builtinNode, cachedFunc.getSelf(), arg1, arg2, arg3);
    }

    @Specialization(guards = {"builtinNode != null", "func.getBuiltinFunction().getFunctionRootNode() == rootNode", "takesSelfArg"}, limit = "getCallSiteInlineCacheMaxDepth()")
    public static Object callSelfMethod(VirtualFrame frame, @SuppressWarnings("unused") PBuiltinMethod func, Object arg1, Object arg2, Object arg3,
                    @SuppressWarnings("unused") @Cached(value = "func.getBuiltinFunction().getFunctionRootNode()", adopt = false) BuiltinFunctionRootNode rootNode,
                    @SuppressWarnings("unused") @Cached("takesSelfArg(func)") boolean takesSelfArg,
                    @Cached("getBuiltin(frame, func.getBuiltinFunction(), 4, $node)") PythonBuiltinBaseNode builtinNode) {
        return callQuaternaryBuiltin(frame, builtinNode, func.getSelf(), arg1, arg2, arg3);
    }

    @ForceQuickening
    @Specialization(guards = {"isSingleContext()", "cachedFunc != null", "hasSimpleSignature(cachedFunc, 3)", "isSameObject(func, cachedFunc)"}, excludeForUncached = true, //
                    assumptions = "cachedFunc.getCodeStableAssumption()", limit = "getCallSiteInlineCacheMaxDepth()")
    public static Object callPFunction(VirtualFrame frame, @SuppressWarnings("unused") Object func, Object arg1, Object arg2, Object arg3,
                    @Bind Node inliningTarget,
                    @SuppressWarnings("unused") @Cached(value = "asPFunctionOrNull(func)", weak = true) PFunction cachedFunc,
                    @Cached("createDirectCallNodeFor(cachedFunc)") DirectCallNode callNode,
                    @Exclusive @Cached FunctionDirectInvokeNode invokeNode) {
        Object[] args = PArguments.create(3);
        PArguments.setArgument(args, 0, arg1);
        PArguments.setArgument(args, 1, arg2);
        PArguments.setArgument(args, 2, arg3);
        return invokeNode.execute(frame, inliningTarget, callNode, cachedFunc, args);
    }

    @Specialization(guards = {"cachedFunc != null", "isSingleContext()", "isSameObject(getPFunctionNoCast(func), cachedFunc)", "hasSimpleSignature(cachedFunc, 4)"}, excludeForUncached = true, //
                    assumptions = "cachedFunc.getCodeStableAssumption()", limit = "getCallSiteInlineCacheMaxDepth()")
    public static Object callPMethod(VirtualFrame frame, PMethod func, Object arg1, Object arg2, Object arg3,
                    @Bind Node inliningTarget,
                    @Cached(value = "getPFunction(func)", weak = true) PFunction cachedFunc,
                    @Cached("createDirectCallNodeFor(cachedFunc)") DirectCallNode callNode,
                    @Exclusive @Cached FunctionDirectInvokeNode invokeNode) {
        Object[] args = PArguments.create(4);
        PArguments.setArgument(args, 0, func.getSelf());
        PArguments.setArgument(args, 1, arg1);
        PArguments.setArgument(args, 2, arg2);
        PArguments.setArgument(args, 3, arg3);
        return invokeNode.execute(frame, inliningTarget, callNode, cachedFunc, args);
    }

    @Specialization(replaces = {"doBuiltinFunctionCached", "doBuiltinFunctionCtCached",
                    "doBuiltinMethodCached", "doBuiltinMethodCtCached", "callSelfMethodSingleContext", "callSelfMethod", "callPFunction", "callPMethod"})
    @Megamorphic
    @InliningCutoff
    public static Object call(VirtualFrame frame, Object func, Object arg1, Object arg2, Object arg3,
                    @Bind Node inliningTarget,
                    @Cached CallNode callNode,
                    @Cached InlinedConditionProfile isBoundProfile) {
        if (isBoundProfile.profile(inliningTarget, func instanceof BoundDescriptor)) {
            return callNode.execute(frame, ((BoundDescriptor) func).descriptor, new Object[]{arg2, arg3}, PKeyword.EMPTY_KEYWORDS);
        } else {
            return callNode.execute(frame, func, new Object[]{arg1, arg2, arg3}, PKeyword.EMPTY_KEYWORDS);
        }
    }
}
