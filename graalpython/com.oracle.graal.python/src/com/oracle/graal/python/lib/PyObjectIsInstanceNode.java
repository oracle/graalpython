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
package com.oracle.graal.python.lib;

import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___CLASS__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T___INSTANCECHECK__;

import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.object.ObjectBuiltins;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.type.PythonBuiltinClass;
import com.oracle.graal.python.builtins.objects.type.PythonClass;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.attributes.LookupAttributeInMRONode;
import com.oracle.graal.python.nodes.call.special.CallBinaryMethodNode;
import com.oracle.graal.python.nodes.call.special.LookupSpecialMethodNode;
import com.oracle.graal.python.nodes.classes.IsSubtypeNode;
import com.oracle.graal.python.nodes.object.BuiltinClassProfiles.IsBuiltinClassExactProfile;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.truffle.api.Assumption;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Idempotent;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.strings.TruffleString;

/**
 * Equivalent of CPython's {@code PyObject_IsInstance}. Implements tuple recursion for
 * {@code classinfo} and the {@code __instancecheck__} fallback protocol.
 */
@GenerateInline(false)
@GenerateUncached
@ImportStatic({PGuards.class, PythonBuiltinClassType.class, GetClassNode.class})
public abstract class PyObjectIsInstanceNode extends PyObjectRecursiveBinaryCheckNode {
    @Override
    PyObjectRecursiveBinaryCheckNode createRecursive() {
        return create();
    }

    @Override
    PyObjectRecursiveBinaryCheckNode getUncachedRecursive() {
        return getUncached();
    }

    @NeverDefault
    public static PyObjectIsInstanceNode create() {
        return PyObjectIsInstanceNodeGen.create();
    }

    public static PyObjectIsInstanceNode getUncached() {
        return PyObjectIsInstanceNodeGen.getUncached();
    }

    @Specialization(guards = "isBuiltinClass(cls, PString)", insertBefore = "doRecursiveWithNode")
    @SuppressWarnings("unused")
    static boolean isString(TruffleString instance, Object cls, int depth) {
        return true;
    }

    @Specialization(guards = {"isInteger(instance)", "isBuiltinClass(cls, PInt)"}, insertBefore = "doRecursiveWithNode")
    @SuppressWarnings("unused")
    static boolean isInt(Object instance, Object cls, int depth) {
        return true;
    }

    @Specialization(guards = "hasExactManagedClass(instance, cls)", insertBefore = "doRecursiveWithNode")
    @SuppressWarnings("unused")
    static boolean isExactManagedClass(PythonObject instance, PythonClass cls, int depth) {
        return true;
    }

    @Specialization(guards = "isExactBuiltinClass(instance, cls)", insertBefore = "doRecursiveWithNode")
    @SuppressWarnings("unused")
    static boolean isExactBuiltinClassObject(PythonObject instance, PythonBuiltinClass cls, int depth) {
        return true;
    }

    @Specialization(guards = "isBuiltinClass(instance.getPythonClass(), cls)", insertBefore = "doRecursiveWithNode")
    @SuppressWarnings("unused")
    static boolean isExactBuiltinClassType(PythonObject instance, PythonBuiltinClassType cls, int depth) {
        return true;
    }

    static boolean hasExactManagedClass(PythonObject instance, PythonClass cls) {
        return instance.getPythonClass() == cls;
    }

    static boolean isExactBuiltinClass(PythonObject instance, PythonBuiltinClass cls) {
        return PGuards.isBuiltinClass(instance.getPythonClass(), cls.getType());
    }

    @Specialization(guards = {
                    /* static checks: */ "isSingleContext()", "cachedInstanceClass != null", "hasExactBuiltinTypeMetaclass(cachedCls)", //
                    "cacheableSubtypeResult", //
                    /* dynamic checks: */ "cls == cachedCls", "instance.getShape() == cachedShape"}, //
                    assumptions = "typeStable", limit = "1", insertBefore = "doRecursiveWithNode", excludeForUncached = true)
    @SuppressWarnings("unused")
    static boolean isCachedManagedSubtype(PythonObject instance, PythonManagedClass cls, int depth,
                    @Cached("instance.getShape()") Shape cachedShape,
                    @Cached(value = "getPythonClassOrNull(cachedShape)", weak = true) PythonClass cachedInstanceClass,
                    @Cached(value = "cls", weak = true) PythonManagedClass cachedCls,
                    @Cached("cachedInstanceClass.getTypeStableAssumption()") Assumption typeStable,
                    @Cached("isSubtype(cachedInstanceClass, cachedCls)") boolean subtype,
                    @Cached("canCacheSubtypeResult(cachedInstanceClass, subtype)") boolean cacheableSubtypeResult) {
        return subtype;
    }

    @Idempotent
    static boolean hasExactBuiltinTypeMetaclass(PythonManagedClass cls) {
        // __class__ assignment cannot change to or from the immutable built-in type.
        return PGuards.isBuiltinClass(cls.getPythonClass(), PythonBuiltinClassType.PythonClass);
    }

    static boolean isSubtype(PythonClass derived, PythonManagedClass cls) {
        return IsSubtypeNode.getUncached().execute(derived, cls);
    }

    // Compute the descriptor check during cache initialization, outside compiled guard assertions.
    static boolean canCacheSubtypeResult(PythonClass cls, boolean subtype) {
        return subtype || (cls.getTpSlots().combined_tp_getattro_getattr() == ObjectBuiltins.SLOTS.tp_getattro() && hasStandardClassDescriptor(cls));
    }

    private static boolean hasStandardClassDescriptor(PythonClass cls) {
        // The standard data descriptor returns the actual class, even with an instance dictionary.
        Object descriptor = LookupAttributeInMRONode.lookupSlowPathNoSideEffects(cls, T___CLASS__);
        return ObjectBuiltins.isStandardClassDescriptor(descriptor);
    }

    @Specialization(guards = "!tupleCheckNode.execute(inliningTarget, cls)", insertBefore = "doRecursiveWithNode", limit = "1", replaces = {"isString", "isInt", "isExactManagedClass",
                    "isExactBuiltinClassObject", "isExactBuiltinClassType", "isCachedManagedSubtype"})
    static boolean isInstance(VirtualFrame frame, Object instance, Object cls, @SuppressWarnings("unused") int depth,
                    @Bind Node inliningTarget,
                    @SuppressWarnings("unused") @Cached PyTupleCheckNode tupleCheckNode,
                    @Cached GetClassNode getClsClassNode,
                    @Cached IsBuiltinClassExactProfile classProfile,
                    @Cached GetClassNode getInstanceClassNode,
                    @Cached TypeNodes.IsSameTypeNode isSameTypeNode,
                    @Cached LookupSpecialMethodNode.Dynamic instanceCheckLookup,
                    @Cached CallBinaryMethodNode callInstanceCheck,
                    @Cached PyObjectIsTrueNode isTrueNode,
                    @Cached TypeNodes.GenericInstanceCheckNode genericInstanceCheckNode,
                    @Cached InlinedBranchProfile noInstanceCheckProfile) {
        if (isSameTypeNode.execute(inliningTarget, getInstanceClassNode.execute(inliningTarget, instance), cls)) {
            // Exact match, don't call __instancecheck__
            return true;
        }
        if (classProfile.profileClass(inliningTarget, getClsClassNode.execute(inliningTarget, cls), PythonBuiltinClassType.PythonClass)) {
            // Avoid the lookup and call overhead when we know we're calling type.__instancecheck__.
            return genericInstanceCheckNode.execute(frame, inliningTarget, instance, cls);
        }
        Object method = instanceCheckLookup.execute(frame, inliningTarget, getClsClassNode.execute(inliningTarget, cls), T___INSTANCECHECK__, cls);
        if (PGuards.isNoValue(method)) {
            noInstanceCheckProfile.enter(inliningTarget);
            return genericInstanceCheckNode.execute(frame, inliningTarget, instance, cls);
        }
        Object result = callInstanceCheck.executeObject(frame, method, cls, instance);
        return isTrueNode.execute(frame, result);
    }
}
