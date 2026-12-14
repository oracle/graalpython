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
package com.oracle.graal.python.builtins.objects.type;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.TypeError;
import static com.oracle.graal.python.builtins.objects.cext.structs.CFields.PyTypeObject__tp_flags;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readLongField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writeLongField;
import static com.oracle.graal.python.builtins.objects.type.TypeFlags.IS_ABSTRACT;
import static com.oracle.graal.python.builtins.objects.type.TypeFlags.MANAGED_DICT;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___DOC__;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.CExtNodes.EnsurePythonObjectNode;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionInvoker;
import com.oracle.graal.python.builtins.objects.cext.capi.NativeCAPISymbol;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeInternalNode;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.ComputeMroNode;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetSubclassesAsArrayNode;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetSubclassesNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.storage.MroSequenceStorage;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.CompilationFinal;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleString.CodePointAtIndexUTF32Node;
import com.oracle.truffle.api.strings.TruffleString.CodePointLengthNode;

public abstract class PythonManagedClass extends PythonObject implements PythonAbstractClass {
    @CompilationFinal private Object base;
    @CompilationFinal(dimensions = 1) private PythonAbstractClass[] baseClasses;

    @CompilationFinal private MroSequenceStorage methodResolutionOrder;

    private long flags;

    private final PDict subClasses;
    /**
     * This field is positioned to be at the same offset as the one in
     * {@link com.oracle.graal.python.builtins.PythonBuiltinClassType#slots}. I found that the
     * compiler in the lower tier will then unify the diamond because it's actually reading at the
     * same offset from the object pointer, and that gave a small but measurable speedup.
     */
    protected TpSlots tpSlots;
    @CompilationFinal private Shape instanceShape;
    private TruffleString name;
    private TruffleString qualName;
    private int indexedSlotCount;

    /** {@code true} if the MRO contains a native class. */
    private final boolean needsNativeAllocation;
    @CompilationFinal private boolean mroInitialized = false;

    public PTuple mroStore;
    public PTuple basesTuple;

    @TruffleBoundary
    protected PythonManagedClass(Node location, PythonLanguage lang, Object typeClass, Shape classShape, Shape instanceShape, TruffleString name, Object base, PythonAbstractClass[] baseClasses,
                    TpSlots slots, long flags) {
        this(location, lang, typeClass, classShape, instanceShape, name, true, true, base, baseClasses, slots, flags);
    }

    @TruffleBoundary
    @SuppressWarnings("this-escape")
    protected PythonManagedClass(Node location, PythonLanguage lang, Object typeClass, Shape classShape, Shape instanceShape, TruffleString name, boolean invokeMro, boolean initDocAttr,
                    Object base, PythonAbstractClass[] baseClasses, TpSlots slots, long flags) {
        super(typeClass, classShape);
        this.name = name;
        this.qualName = name;
        this.base = base;
        this.tpSlots = slots;
        this.flags = flags;

        this.methodResolutionOrder = new MroSequenceStorage(name, 0);
        // following code may read and even override methodResolutionOrder

        if (baseClasses.length == 1 && baseClasses[0] == null) {
            this.baseClasses = new PythonAbstractClass[]{};
        } else {
            unsafeSetSuperClass(baseClasses);
        }

        this.setMRO(ComputeMroNode.doSlowPath(location, this, invokeMro));
        if (invokeMro) {
            mroInitialized = true;
        }

        this.needsNativeAllocation = computeNeedsNativeAllocation();

        if (initDocAttr) {
            setAttribute(T___DOC__, PNone.NONE);
        }

        if (instanceShape != null) {
            this.instanceShape = instanceShape;
        } else {
            // provide our instances with a fresh shape tree
            this.instanceShape = lang.getShapeForClass(this);
        }

        this.subClasses = PFactory.createDict(lang);
    }

    public boolean isMROInitialized() {
        return mroInitialized;
    }

    /**
     * Invoke metaclass mro() method and set the result as new method resolution order.
     */
    @TruffleBoundary
    public void invokeMro(Node node) {
        PythonAbstractClass[] mro = ComputeMroNode.invokeMro(node, this);
        if (mro != null) {
            this.setMRO(mro);
        }
        mroInitialized = true;
    }

    public int getIndexedSlotCount() {
        return indexedSlotCount;
    }

    public void setIndexedSlotCount(int indexedSlotCount) {
        this.indexedSlotCount = indexedSlotCount;
    }

    public final TpSlots getTpSlots() {
        return tpSlots;
    }

    public final Shape getInstanceShape() {
        return instanceShape;
    }

    Object getBase() {
        return base;
    }

    public void setMRO(PythonAbstractClass[] mro) {
        if (methodResolutionOrder != null) {
            methodResolutionOrder.lookupChanged();
        }
        methodResolutionOrder = new MroSequenceStorage(name, mro);
    }

    public MroSequenceStorage getMethodResolutionOrder() {
        return methodResolutionOrder;
    }

    public TruffleString getQualName() {
        return qualName;
    }

    public void setQualName(TruffleString qualName) {
        this.qualName = qualName;
        if (isNative()) {
            PythonContext.get(null).getCApiContext().updateNativeTypeName(this, true);
        }
    }

    public TruffleString getName() {
        return name;
    }

    public void setName(TruffleString name) {
        this.name = name;
        if (isNative()) {
            PythonContext.get(null).getCApiContext().updateNativeTypeName(this, false);
        }
    }

    public final long getFlags() {
        return flags;
    }

    public final void setFlags(long flags) {
        long changed = this.flags ^ flags;
        this.flags = flags;
        if (changed != 0 && isNative()) {
            updateNativeFlags(flags, changed);
        }
    }

    @TruffleBoundary
    private void updateNativeFlags(long flags, long changed) {
        long pointer = getNativePointer();
        long nativeFlags = readLongField(pointer, PyTypeObject__tp_flags);
        writeLongField(pointer, PyTypeObject__tp_flags, (nativeFlags & ~changed) | (flags & changed));
    }

    public boolean isAbstractClass() {
        return (flags & IS_ABSTRACT) != 0;
    }

    public void setAbstractClass(boolean abstractClass) {
        setFlags(abstractClass ? flags | IS_ABSTRACT : flags & ~IS_ABSTRACT);
    }

    private boolean computeNeedsNativeAllocation() {
        for (PythonAbstractClass cls : getMethodResolutionOrder().getInternalClassArray()) {
            if (PGuards.isNativeClass(cls)) {
                return true;
            }
        }
        return false;
    }

    @Override
    @TruffleBoundary
    public void setAttribute(TruffleString key, Object value) {
        super.setAttribute(key, value);
        onAttributeUpdate(key, value);
    }

    /**
     * Note: there are these exclusive hooks for attribute update or MRO change:
     * <ul>
     *     <li>This method {@link #onAttributeUpdate(TruffleString, Object)}</li>
     *     <li>Implementation of C API {@code PyType_Modified}</li>
     *     <li>{@link #setBases(Node, Object, PythonAbstractClass[])}, which calls
     *     {@link #setMRO(PythonAbstractClass[])} on each affected class</li>
     * </ul>
     * Each of them has slightly different semantics to match CPython behavior.
     */
    @TruffleBoundary
    public void onAttributeUpdate(TruffleString key, Object value) {
        onAttributeUpdate(key, value, GetSubclassesAsArrayNode.executeRecursiveUncached(this));
    }

    final void onAttributeUpdate(TruffleString key, Object value, PythonAbstractClass[] allSubclasses) {
        onAttributeUpdateSelf(key, value);
        callOnAttributeUpdateOnSubclasses(key, value, allSubclasses);
        if (TpSlots.canBeSpecialMethod(key, CodePointLengthNode.getUncached(), CodePointAtIndexUTF32Node.getUncached())) {
            if (this.tpSlots != null) {
                // This is called during type instantiation from copyDictSlots when the tp slots are
                // not initialized yet.
                // Note: updateSlot also handles subclasses
                TpSlots.updateSlot(this, key, allSubclasses);
            }
        }
    }

    /**
     * Non-recursive part of the {@link #onAttributeUpdate(TruffleString, Object)}.
     */
    void onAttributeUpdateSelf(TruffleString key, Object value) {
        methodResolutionOrder.invalidateFinalAttributeAssumption(key);
    }

    @TruffleBoundary
    public static void onAttributeUpdateNative(PythonAbstractNativeObject nativeClass, TruffleString key, Object value) {
        assert TypeNodes.IsTypeNode.executeUncached(nativeClass);
        PythonAbstractClass[] allSubclasses = GetSubclassesAsArrayNode.executeRecursiveUncached(nativeClass);
        onAttributeUpdateNativeSelf(nativeClass, key);
        callOnAttributeUpdateOnSubclasses(key, value, allSubclasses);
        if (TpSlots.canBeSpecialMethod(key, CodePointLengthNode.getUncached(), CodePointAtIndexUTF32Node.getUncached())) {
            // Note: updateSlot also handles subclasses
            TpSlots.updateSlot(nativeClass, key, allSubclasses);
        }
    }

    @TruffleBoundary
    private static void onAttributeUpdateNativeSelf(PythonAbstractNativeObject nativeClass, TruffleString key) {
        TypeNodes.GetMroStorageNode.executeUncached(nativeClass).invalidateFinalAttributeAssumption(key);
    }

    private static void callOnAttributeUpdateOnSubclasses(TruffleString key, Object value, PythonAbstractClass[] allSubclasses) {
        for (Object subclass : allSubclasses) {
            if (subclass instanceof PythonManagedClass managedClass) {
                managedClass.onAttributeUpdateSelf(key, value);
            } else if (subclass instanceof PythonAbstractNativeObject nativeClass) {
                onAttributeUpdateNativeSelf(nativeClass, key);
            } else {
                throw CompilerDirectives.shouldNotReachHere("Unexpected subclass type");
            }
        }
    }

    /**
     * This method supports initialization and solves boot-order problems and should not normally be
     * used.
     */
    private void unsafeSetSuperClass(PythonAbstractClass... newBaseClasses) {
        CompilerAsserts.neverPartOfCompilation();
        // TODO: if this is used outside bootstrapping, it needs to call
        // computeMethodResolutionOrder for subclasses.

        assert getBaseClasses() == null || getBaseClasses().length == 0;
        this.baseClasses = newBaseClasses;

        for (PythonAbstractClass base : getBaseClasses()) {
            if (base instanceof PythonManagedClass && !((PythonManagedClass) base).mroInitialized) {
                // TODO should pass node for exception location
                throw PRaiseNode.raiseStatic(null, TypeError, ErrorMessages.CANNOT_EXTEND_INCOMPLETE_P, base);
            }
        }
        for (PythonAbstractClass base : getBaseClasses()) {
            if (base != null) {
                if (PGuards.isNativeClass(base)) {
                    assert EnsurePythonObjectNode.doesNotNeedPromotion(base);
                    try {
                        ExternalFunctionInvoker.invokeTRUFFLE_CHECK_TYPE_READY(
                                        CApiContext.getNativeSymbol(null, NativeCAPISymbol.FUN_TRUFFLE_CHECK_TYPE_READY).getAddress(),
                                        PythonToNativeInternalNode.executeUncached(base, false));
                    } catch (Throwable t) {
                        throw CompilerDirectives.shouldNotReachHere(t);
                    }
                }
                if (this instanceof PythonClass) {
                    // Builtin classes register after their type is initialized.
                    GetSubclassesNode.addSubclass(base, this);
                }
            }
        }
    }

    @TruffleBoundary
    public final void setBases(Node node, Object newBaseClass, PythonAbstractClass[] newBaseClasses) {
        // NOTE: doesn't call onAttributeUpdate() - lookup invalidations are handled in setMRO,
        // we do our own subclasses traversal here
        Object oldBase = getBase();
        PythonAbstractClass[] oldBaseClasses = getBaseClasses();
        PythonAbstractClass[] oldMRO = this.methodResolutionOrder.getInternalClassArray();

        // CPython recursively follows every subclass edge, so in a diamond it may recompute a
        // shared subclass's MRO multiple times and the last recomputation wins. We avoid duplicate
        // recomputations by collecting each subclass once in topological order.
        PythonAbstractClass[] subclassesArray = GetSubclassesAsArrayNode.executeRecursiveUncached(this);
        PythonAbstractClass[][] oldSubClasssMROs = new PythonAbstractClass[subclassesArray.length][];
        for (int i = 0; i < subclassesArray.length; i++) {
            PythonAbstractClass scls = subclassesArray[i];
            if (scls instanceof PythonManagedClass) {
                oldSubClasssMROs[i] = ((PythonManagedClass) scls).methodResolutionOrder.getInternalClassArray();
            }
        }

        try {
            // for what follows see also typeobject.c#type_set_bases()
            this.base = newBaseClass;
            this.baseClasses = newBaseClasses;
            this.setMRO(ComputeMroNode.doSlowPath(node, this));

            for (PythonAbstractClass scls : subclassesArray) {
                if (scls instanceof PythonManagedClass pmc) {
                    pmc.setMRO(ComputeMroNode.doSlowPath(node, scls));
                }
            }
        } catch (PException pe) {
            // undo
            if (this.baseClasses == newBaseClasses) {
                // take no action if bases were replaced through reentrance
                // revert only if set in this call
                // e.g. the mro() call might have manipulated __bases__
                this.base = oldBase;
                this.baseClasses = oldBaseClasses;
            }
            this.setMRO(oldMRO);

            for (int i = 0; i < subclassesArray.length; i++) {
                PythonAbstractClass scls = subclassesArray[i];
                if (oldSubClasssMROs[i] != null) {
                    PythonManagedClass pmc = (PythonManagedClass) scls;
                    pmc.setMRO(oldSubClasssMROs[i]);
                }
            }
            throw pe;
        }

        if (this.baseClasses == newBaseClasses) {
            // take no action if bases were replaced through reentrance
            for (PythonAbstractClass base : oldBaseClasses) {
                if (base instanceof PythonManagedClass) {
                    GetSubclassesNode.removeSubclass(base, this);
                }
            }
            for (PythonAbstractClass base : newBaseClasses) {
                if (base instanceof PythonManagedClass) {
                    GetSubclassesNode.addSubclass(base, this);
                }
            }
            if (this instanceof PythonClass) {
                TpSlots.updateAllSlots(this, subclassesArray);
            }
        }
    }

    final PDict getSubClasses() {
        return subClasses;
    }

    @Override
    public String toString() {
        CompilerAsserts.neverPartOfCompilation();
        return String.format("<class '%s'>", qualName);
    }

    public final PythonAbstractClass[] getBaseClasses() {
        return baseClasses;
    }

    public boolean needsNativeAllocation() {
        return needsNativeAllocation;
    }

    public static boolean isInstance(Object object) {
        return object instanceof PythonClass || object instanceof PythonBuiltinClass;
    }

    public static PythonManagedClass cast(Object object) {
        if (object instanceof PythonClass) {
            return (PythonClass) object;
        } else {
            return (PythonBuiltinClass) object;
        }
    }

    /**
     * Sets the {@link PythonObject#HAS_SLOTS_BUT_NO_DICT_FLAG} shape flag in the
     * {@code instanceShape}. This method must not be called after the type has been initialized and
     * used.
     */
    @TruffleBoundary
    public void setHasSlotsButNoDictFlag() {
        instanceShape = PythonLanguage.getShapeForClassWithoutDict(this);
        setFlags(flags & ~MANAGED_DICT);
    }
}
