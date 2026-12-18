/*
 * Copyright (c) 2017, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.nodes.attributes;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.Python3Core;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.type.MroShape;
import com.oracle.graal.python.builtins.objects.type.MroShape.MroShapeLookupResult;
import com.oracle.graal.python.builtins.objects.type.PythonAbstractClass;
import com.oracle.graal.python.builtins.objects.type.PythonClass;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetMroStorageNode;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.IsSameTypeNode;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.exception.StacktracelessCheckedException;
import com.oracle.graal.python.runtime.sequence.storage.MroSequenceStorage;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.Assumption;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Idempotent;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.NonIdempotent;
import com.oracle.truffle.api.dsl.ReportPolymorphism.Megamorphic;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.nodes.EncapsulatingNodeReference;
import com.oracle.truffle.api.nodes.ExplodeLoop;
import com.oracle.truffle.api.nodes.ExplodeLoop.LoopExplosionKind;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

@ImportStatic(PythonOptions.class)
public abstract class LookupAttributeInMRONode extends PNodeWithContext {

    public final Object execute(Frame frame, Object klass) {
        try {
            return executeInternal(frame, klass);
        } catch (MROChangedException e) {
            // This exception can occur only during specialization
            CompilerDirectives.transferToInterpreterAndInvalidate();
            return e.result;
        }
    }

    protected abstract Object executeInternal(Frame frame, Object klass) throws MROChangedException;

    @ImportStatic(PythonUtils.class)
    @GenerateUncached
    @GenerateInline(false)
    public abstract static class Dynamic extends PNodeWithContext {
        public abstract Object execute(Frame frame, Object klass, TruffleString key);

        @Specialization(guards = "equalNode.execute(key, cachedKey, TS_ENCODING)", limit = "2")
        static Object lookupConstantMROEquals(Frame frame, Object klass, TruffleString key,
                        @Bind Node inliningTarget,
                        @Cached("key") TruffleString cachedKey,
                        @Cached @Shared TruffleString.EqualNode equalNode,
                        @Cached("create(cachedKey)") LookupAttributeInMRONode lookup) {
            return lookup.execute(frame, klass);
        }

        // Merged PythonBuiltinClassType and generic cases to have single @InliningCutoff
        @InliningCutoff
        @Specialization(replaces = "lookupConstantMROEquals")
        static Object lookupGeneric(Frame frame, Object klass, TruffleString key,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile pbctProfile,
                        @Cached(inline = false) ReadAttributeFromPythonObjectNode readPBCTAttrNode,
                        @Cached GetMroStorageNode getMroNode,
                        @Cached ReadAttributeFromObjectNode readAttrNode) {
            if (pbctProfile.profile(inliningTarget, klass instanceof PythonBuiltinClassType)) {
                return findAttr(PythonContext.get(inliningTarget), (PythonBuiltinClassType) klass, key, readPBCTAttrNode);
            } else {
                return lookup(frame, key, getMroNode.execute(inliningTarget, klass), readAttrNode, false);
            }
        }

        @NeverDefault
        public static LookupAttributeInMRONode.Dynamic create() {
            return LookupAttributeInMRONodeGen.DynamicNodeGen.create();
        }

        public static LookupAttributeInMRONode.Dynamic getUncached() {
            return LookupAttributeInMRONodeGen.DynamicNodeGen.getUncached();
        }
    }

    final boolean skipNonStaticBases;

    /**
     * The suffix lookup used by super. Its result depends on the starting type as well as the
     * receiver MRO. Reuse the ordinary lookup cache of the next class only when its MRO is exactly
     * the suffix being searched, and separately guard the receiver's MRO against changes.
     */
    @GenerateUncached
    @GenerateInline(false)
    public abstract static class Super extends PNodeWithContext {
        /** Distinguish an empty suffix from a searched suffix with a missing attribute. */
        public static final Object NO_MRO_SUFFIX = new Object();

        public final Object execute(Frame frame, Object type, Object objectType, TruffleString key) {
            try {
                return executeInternal(frame, type, objectType, key);
            } catch (MROChangedException e) {
                // This exception can occur only during specialization
                CompilerDirectives.transferToInterpreterAndInvalidate();
                return e.result;
            }
        }

        protected abstract Object executeInternal(Frame frame, Object type, Object objectType, TruffleString key) throws MROChangedException;

        @Specialization(guards = {"isSingleContext()", "type == cachedType", "objectType == cachedObjectType", "key == cachedKey",
                        "cachedResult != null", "result != null"}, assumptions = {"cachedResult.mroStable", "cachedResult.attributeStable"}, limit = "3")
        static Object cached(Frame frame, Object type, Object objectType, TruffleString key,
                        @Bind Node inliningTarget,
                        @Cached(value = "type", weak = true) Object cachedType,
                        @Cached(value = "objectType", weak = true) Object cachedObjectType,
                        @Cached("key") TruffleString cachedKey,
                        @Cached("createCache(frame, inliningTarget, cachedType, cachedObjectType, cachedKey)") SuperLookupResult cachedResult,
                        @Bind("getCachedValue(cachedResult)") Object result) {
            return result;
        }

        @NonIdempotent
        static Object getCachedValue(SuperLookupResult result) {
            return result == null || result.attribute.getAssumption() == null ? null : result.attribute.getValue();
        }

        @Specialization(replaces = "cached")
        static Object generic(Frame frame, Object type, Object objectType, TruffleString key,
                        @Bind Node inliningTarget,
                        @Cached GetMroStorageNode getMroNode,
                        @Cached IsSameTypeNode isSameTypeNode,
                        @Cached ReadAttributeFromObjectNode readAttrNode) {
            PythonAbstractClass[] mro = getMroNode.execute(inliningTarget, objectType).getInternalClassArray();
            int i = 0;
            while (i < mro.length && !isSameTypeNode.execute(inliningTarget, type, mro[i])) {
                i++;
            }
            LoopNode.reportLoopCount(inliningTarget, i);
            if (i + 1 >= mro.length) {
                return NO_MRO_SUFFIX;
            }
            for (i++; i < mro.length; i++) {
                Object value = readAttrNode.execute(frame, mro[i], key);
                if (value != PNone.NO_VALUE) {
                    return value;
                }
            }
            return PNone.NO_VALUE;
        }

        static final class SuperLookupResult {
            final Assumption mroStable;
            final Assumption attributeStable;
            final MroSequenceStorage.FinalAttributeAssumptionPair attribute;

            SuperLookupResult(Assumption mroStable, MroSequenceStorage.FinalAttributeAssumptionPair attribute) {
                this.mroStable = mroStable;
                this.attributeStable = attribute.getAssumption();
                this.attribute = attribute;
            }
        }

        static SuperLookupResult createCache(Frame frame, Node node, Object type, Object objectType, TruffleString key) throws MROChangedException {
            CompilerAsserts.neverPartOfCompilation();
            MroSequenceStorage mro = GetMroStorageNode.executeUncached(objectType);
            PythonAbstractClass[] classes = mro.getInternalClassArray();
            int i = 0;
            while (i < classes.length && !IsSameTypeNode.executeUncached(type, classes[i])) {
                i++;
            }
            int start = i + 1;
            if (start >= classes.length) {
                return null;
            }
            MroSequenceStorage suffix = GetMroStorageNode.executeUncached(classes[start]);
            if (suffix.length() != classes.length - start) {
                return null;
            }
            for (i = 0; i < suffix.length(); i++) {
                if (!IsSameTypeNode.executeUncached(classes[start + i], suffix.getPythonClassItemNormalized(i))) {
                    return null;
                }
            }
            // The attribute assumption belongs to the suffix class. Changing the receiver's
            // __bases__ can select a different suffix without invalidating that assumption, so
            // we must also guard the receiver's MRO.
            Assumption mroStable = mro.getLookupStableAssumption();
            if (!mroStable.isValid()) {
                return null;
            }
            MroSequenceStorage.FinalAttributeAssumptionPair attribute = findAttrAndAssumptionInMRO(frame, node, classes[start], key, false);
            if (attribute.getAssumption() == null) {
                return null;
            }
            if (!mroStable.isValid()) {
                // Key comparisons may change only the receiver MRO. Return the computed
                // result without caching it or repeating the side effects in generic lookup.
                throw new MROChangedException(attribute.getValue());
            }
            return new SuperLookupResult(mroStable, attribute);
        }
    }

    final TruffleString key;

    public LookupAttributeInMRONode(TruffleString key, boolean skipNonStaticBases) {
        this.key = key;
        this.skipNonStaticBases = skipNonStaticBases;
    }

    @NeverDefault
    public static LookupAttributeInMRONode create(TruffleString key) {
        return LookupAttributeInMRONodeGen.create(key, false);
    }

    /**
     * Specific case to facilitate lookup on native and built-in classes only. This is useful for
     * certain slot wrappers.
     */
    @NeverDefault
    public static LookupAttributeInMRONode createForLookupOfUnmanagedClasses(TruffleString key) {
        return LookupAttributeInMRONodeGen.create(key, true);
    }

    @NeverDefault
    public static Object findAttr(PythonBuiltinClassType klass, TruffleString key) {
        CompilerAsserts.neverPartOfCompilation(); // Use overload with Python3Core and pass PythonContext.get(node)
        return findAttr(PythonContext.get(null), klass, key, ReadAttributeFromPythonObjectNode.getUncached());
    }

    @NeverDefault
    static Object findAttr(Python3Core core, PythonBuiltinClassType klass, TruffleString key) {
        return findAttr(core, klass, key, ReadAttributeFromPythonObjectNode.getUncached());
    }

    public static Object findAttr(Python3Core core, PythonBuiltinClassType klass, TruffleString key, ReadAttributeFromPythonObjectNode readAttrNode) {
        PythonBuiltinClassType current = klass;
        Object value = PNone.NO_VALUE;
        while (current != null) {
            value = readAttrNode.execute(core.lookupType(current), key);
            if (value != PNone.NO_VALUE) {
                return value;
            }
            current = current.getBase();
        }
        return value;
    }

    @Idempotent
    static boolean canCache(Object value) {
        return value instanceof Long ||
                        value instanceof Integer ||
                        value instanceof Boolean ||
                        value instanceof Double ||
                        value instanceof PNone;
    }

    @Specialization(guards = {"klass == cachedKlass", "isSingleContext() || canCache(cachedValue)"}, limit = "getAttributeAccessInlineCacheMaxDepth()")
    static Object lookupPBCTCached(PythonBuiltinClassType klass,
                    @Cached("klass") PythonBuiltinClassType cachedKlass,
                    @Cached("findAttr(getContext(), cachedKlass, key)") Object cachedValue) {
        return cachedValue;
    }

    private static boolean skipNonStaticBase(Object clsObj, boolean skipNonStaticBases) {
        return skipNonStaticBases && clsObj instanceof PythonClass && !((PythonClass) clsObj).isStaticBase();
    }

    @SuppressWarnings("serial")
    public static class MROChangedException extends StacktracelessCheckedException {
        final Object result;

        public MROChangedException(Object result) {
            this.result = result;
        }
    }

    MroSequenceStorage.FinalAttributeAssumptionPair findAttrAndAssumptionInMRO(Frame frame, Object klass) throws MROChangedException {
        return findAttrAndAssumptionInMRO(frame, this, klass, key, skipNonStaticBases);
    }

    @NeverDefault
    static MroSequenceStorage.FinalAttributeAssumptionPair findAttrAndAssumptionInMRO(Frame frame, Node n, Object klass, TruffleString key, boolean skipNonStaticBases)
                    throws MROChangedException {
        CompilerAsserts.neverPartOfCompilation();
        // Regarding potential side effects to MRO caused by __eq__ of the keys in the dicts that we
        // search through: CPython seems to read the MRO once and then compute the result also
        // ignoring the side effects. Moreover, CPython has lookup cache, so the side effects
        // may or may not be visible during subsequent lookups. We want to avoid triggering the side
        // effects twice
        MroSequenceStorage mro = GetMroStorageNode.executeUncached(klass);
        MroSequenceStorage.FinalAttributeAssumptionPair assumptionNode = mro.getFinalAttributeAssumption(key);
        if (assumptionNode != null) {
            return assumptionNode;
        }
        MroSequenceStorage.FinalAttributeAssumptionPair assumptionPair = new MroSequenceStorage.FinalAttributeAssumptionPair();
        // Put a new assumption in place in case the MRO changes during the lookup
        mro.putFinalAttributeAssumption(key, assumptionPair);
        EncapsulatingNodeReference nodeRef = EncapsulatingNodeReference.getCurrent();
        Node prev = nodeRef.set(n);
        Object result = PNone.NO_VALUE;
        try {
            for (int i = 0; i < mro.length(); i++) {
                PythonAbstractClass clsObj = mro.getPythonClassItemNormalized(i);
                if (skipNonStaticBase(clsObj, skipNonStaticBases)) {
                    continue;
                }
                Object value = ReadAttributeFromObjectNode.getUncached().execute(frame, clsObj, key);
                if (value != PNone.NO_VALUE) {
                    result = value;
                    break;
                }
            }
        } finally {
            nodeRef.set(prev);
        }
        if (assumptionPair.getAssumption() == null) {
            // MRO changed during lookup. To avoid reexecuting the side-effects, return via
            // exception. This should abort the specialization
            throw new MROChangedException(result);
        }
        assumptionPair.setValue(result);
        return assumptionPair;
    }

    // The final attribute assumptions stored in the MRO are shared by all lookups of the key, so
    // they must not hold the result of a lookup that skips the non-static bases
    @Specialization(guards = {"isSingleContext()", "!skipNonStaticBases", "isSameTypeNode.execute(inliningTarget, cachedKlass, klass)", "cachedAttrInMROInfo.getAssumption() != null"}, //
                    limit = "getAttributeAccessInlineCacheMaxDepth()", //
                    assumptions = "cachedAttrInMROInfo.getAssumption()")
    static Object lookupConstantMROCached(Frame frame, Object klass,
                    @Bind Node inliningTarget,
                    @Cached(value = "klass", weak = true) Object cachedKlass,
                    @Cached IsSameTypeNode isSameTypeNode,
                    @Cached("findAttrAndAssumptionInMRO(frame, cachedKlass)") MroSequenceStorage.FinalAttributeAssumptionPair cachedAttrInMROInfo) {
        return cachedAttrInMROInfo.getValue();
    }

    // The slow-path specializations are extracted in a separate node to have a single cutoff from
    // the fast path
    @InliningCutoff
    @Specialization(replaces = {"lookupPBCTCached", "lookupConstantMROCached"})
    Object lookupSlowPath(Frame frame, Object klass,
                    @Cached SlowPath slowPathNode) {
        return slowPathNode.execute(frame, klass, key, skipNonStaticBases);
    }

    public abstract static class SlowPath extends PNodeWithContext {

        @Child private GetMroStorageNode getMroNode;

        public abstract Object execute(Frame frame, Object klass, TruffleString key, boolean skipNonStaticBases);

        static PythonBuiltinClassType findOwnerInMro(Python3Core core, PythonBuiltinClassType klass, TruffleString key) {
            PythonBuiltinClassType current = klass;
            ReadAttributeFromPythonObjectNode readNode = ReadAttributeFromPythonObjectNode.getUncached();
            while (current != null) {
                if (readNode.execute(core.lookupType(current), key) != PNone.NO_VALUE) {
                    return current;
                }
                current = current.getBase();
            }
            return null;
        }

        // used to be replaces = lookupPBCTCached
        @Specialization(guards = "klass == cachedKlass", limit = "getAttributeAccessInlineCacheMaxDepth()")
        Object lookupPBCTCachedOwner(PythonBuiltinClassType klass, TruffleString key, boolean skipNonStaticBases,
                        @Cached("klass") PythonBuiltinClassType cachedKlass,
                        @Cached("findOwnerInMro(getContext(), cachedKlass, key)") PythonBuiltinClassType ownerKlass,
                        @Shared @Cached(inline = false) ReadAttributeFromPythonObjectNode readAttrNode) {
            if (ownerKlass == null) {
                return PNone.NO_VALUE;
            } else {
                return readAttrNode.execute(PythonContext.get(this).lookupType(ownerKlass), key);
            }
        }

        @Specialization(replaces = "lookupPBCTCachedOwner")
        Object lookupPBCTGeneric(PythonBuiltinClassType klass, TruffleString key, boolean skipNonStaticBases,
                        @Shared @Cached(inline = false) ReadAttributeFromPythonObjectNode readAttrNode) {
            return findAttr(PythonContext.get(this), klass, key, readAttrNode);
        }

        // This specialization works well only for multi-context mode
        // Note: MroShape creation and updates are disabled in multi-context mode, see
        // PythonClass#initializeMroShape
        @Specialization(guards = {"!isSingleContext()", "cachedMroShape != null", "klass.getMroShape() == cachedMroShape"}, //
                        limit = "getAttributeAccessInlineCacheMaxDepth()")
        Object lookupConstantMROShape(PythonClass klass, TruffleString key, boolean skipNonStaticBases,
                        @Cached("klass.getMroShape()") MroShape cachedMroShape,
                        @Cached("lookupInMroShape(cachedMroShape, klass, key)") MroShapeLookupResult lookupResult) {
            return lookupResult.getFromMro(getMro(klass), key);
        }

        @NeverDefault
        static ReadAttributeFromObjectNode[] create(int size) {
            ReadAttributeFromObjectNode[] nodes = new ReadAttributeFromObjectNode[size];
            for (int i = 0; i < size; i++) {
                nodes[i] = ReadAttributeFromObjectNode.create();
            }
            return nodes;
        }

        @Specialization(guards = {"isSingleContext()", "isSameTypeNode.execute(inliningTarget, cachedKlass, klass)", "mroLength < 32"}, //
                        limit = "getAttributeAccessInlineCacheMaxDepth()", //
                        replaces = "lookupConstantMROShape", //
                        assumptions = "lookupStable")
        @ExplodeLoop(kind = LoopExplosionKind.FULL_UNROLL_UNTIL_RETURN)
        static Object lookupConstantMRO(Frame frame, Object klass, TruffleString key, boolean skipNonStaticBases,
                        @Bind Node inliningTarget,
                        @Cached("klass") Object cachedKlass,
                        @Cached IsSameTypeNode isSameTypeNode,
                        @Cached("getMroUncached(cachedKlass)") MroSequenceStorage mro,
                        @Cached("mro.getLookupStableAssumption()") Assumption lookupStable,
                        @Cached("mro.length()") int mroLength,
                        @Cached("create(mroLength)") ReadAttributeFromObjectNode[] readAttrNodes) {
            for (int i = 0; i < mroLength; i++) {
                Object kls = mro.getPythonClassItemNormalized(i);
                if (skipNonStaticBase(kls, skipNonStaticBases)) {
                    continue;
                }
                Object value = readAttrNodes[i].execute(frame, kls, key);
                if (value != PNone.NO_VALUE) {
                    return value;
                }
            }
            return PNone.NO_VALUE;
        }

        // used to be replaces = lookupConstantMROCached
        @Specialization(guards = {"mroLength == cachedMroLength", "cachedMroLength < 32"}, //
                        replaces = "lookupConstantMRO", //
                        limit = "getAttributeAccessInlineCacheMaxDepth()")
        @ExplodeLoop(kind = LoopExplosionKind.FULL_UNROLL_UNTIL_RETURN)
        Object lookupCachedLen(Frame frame, Object klass, TruffleString key, boolean skipNonStaticBases,
                        @Bind("getMro(klass)") MroSequenceStorage mro,
                        @Bind("mro.length()") int mroLength,
                        @Cached("mro.length()") int cachedMroLength,
                        @Cached("create(cachedMroLength)") ReadAttributeFromObjectNode[] readAttrNodes) {
            for (int i = 0; i < cachedMroLength; i++) {
                Object kls = mro.getPythonClassItemNormalized(i);
                if (skipNonStaticBase(kls, skipNonStaticBases)) {
                    continue;
                }
                Object value = readAttrNodes[i].execute(frame, kls, key);
                if (value != PNone.NO_VALUE) {
                    return value;
                }
            }
            return PNone.NO_VALUE;
        }

        // used to be replaces = lookupConstantMROCached
        @Specialization(replaces = {"lookupConstantMRO", "lookupCachedLen"})
        @Megamorphic
        @InliningCutoff
        Object lookupGeneric(Frame frame, Object klass, TruffleString key, boolean skipNonStaticBases,
                        @Cached ReadAttributeFromObjectNode readAttrNode) {
            return lookup(frame, key, getMro(klass), readAttrNode, skipNonStaticBases);
        }

        public MroShapeLookupResult lookupInMroShape(MroShape shape, Object klass, TruffleString key) {
            assert !PythonOptions.detailedAssertionsEnabled() || MroShape.validate(klass, PythonLanguage.get(this));
            return shape.lookup(key);
        }

        GetMroStorageNode ensureGetMroNode() {
            if (getMroNode == null) {
                CompilerDirectives.transferToInterpreterAndInvalidate();
                getMroNode = insert(GetMroStorageNode.create());
            }
            return getMroNode;
        }

        MroSequenceStorage getMro(Object clazz) {
            return ensureGetMroNode().executeCached(clazz);
        }

        static MroSequenceStorage getMroUncached(Object clazz) {
            return GetMroStorageNode.executeUncached(clazz);
        }

    }

    @TruffleBoundary
    public static Object lookupSlowPath(Object klass, TruffleString key) {
        return lookup(null, key, GetMroStorageNode.executeUncached(klass), ReadAttributeFromObjectNode.getUncached(), false);
    }

    public static Object lookup(Frame frame, TruffleString key, MroSequenceStorage mro, ReadAttributeFromObjectNode readTypeAttrNode, boolean skipNonStaticBases) {
        for (int i = 0; i < mro.length(); i++) {
            Object kls = mro.getPythonClassItemNormalized(i);
            if (skipNonStaticBase(kls, skipNonStaticBases)) {
                continue;
            }
            Object value = readTypeAttrNode.execute(frame, kls, key);
            if (value != PNone.NO_VALUE) {
                return value;
            }
        }
        return PNone.NO_VALUE;
    }

    /**
     * Returns null if the class has no initialized MRO or if probing a dictionary might
     * execute Python code through key comparison.
     */
    public static Object lookupSlowPathNoSideEffects(Object klass, TruffleString key) {
        CompilerAsserts.neverPartOfCompilation();
        if (!(klass instanceof PythonManagedClass managedClass) || !managedClass.isMROInitialized()) {
            return null;
        }
        MroSequenceStorage mro = managedClass.getMethodResolutionOrder();
        for (int i = 0; i < mro.length(); i++) {
            PythonAbstractClass kls = mro.getPythonClassItemNormalized(i);
            Object value = ReadAttributeFromObjectNoSideEffects.readFromMroEntry(kls, key);
            if (value == null) {
                return null;
            }
            if (value != PNone.NO_VALUE) {
                return value;
            }
        }
        return PNone.NO_VALUE;
    }
}
