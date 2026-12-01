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
package com.oracle.graal.python.builtins.objects.object;

import static com.oracle.graal.python.builtins.objects.cext.capi.CApiContext.USE_PINNED_NATIVE_COMPANIONS;
import static com.oracle.graal.python.nodes.truffle.TruffleStringMigrationHelpers.assertNoJavaString;

import java.util.ArrayList;
import java.util.List;

import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.PinnedGraalPyObject;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeCompanions;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonObjectReference;
import com.oracle.graal.python.builtins.objects.common.DynamicObjectStorage;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.IsSameTypeNode;
import com.oracle.graal.python.nodes.HiddenAttr;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.object.GetDictIfExistsNode;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.DynamicObject;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.strings.TruffleString;

public class PythonObject extends PythonAbstractObject {
    /**
     * Indicates that the object doesn't allow {@code __dict__}, but may have slots
     */
    public static final byte HAS_SLOTS_BUT_NO_DICT_FLAG = 0b1;
    /**
     * Indicates that the shape has some properties that may contain {@link PNone#NO_VALUE} and
     * therefore the shape itself is not enough to resolve any lookups. This flag is maintained only
     * for types and not for all Python objects.
     */
    public static final byte HAS_NO_VALUE_PROPERTIES = 0b10;
    /**
     * Indicates that the object has the dict hidden key set. Use {@link #HAS_MATERIALIZED_DICT} to
     * determine if the dict must be used.
     */
    public static final byte HAS_DICT = 0b100;
    /**
     * Indicates that the object has a dict in the form of an actual dictionary that is not backed
     * by this object, i.e., is disconnected from the {@link DynamicObject} properties of this
     * object. If this flag is set, all property accesses must operate on the dictionary object.
     */
    public static final byte HAS_MATERIALIZED_DICT = 0b1000;
    /**
     * Indicates that the object is a static base in the CPython's tp_new_wrapper sense.
     *
     * @see com.oracle.graal.python.nodes.function.builtins.WrapTpNew
     */
    public static final byte IS_STATIC_BASE = 0b10000;

    /**
     * Reference count of an object that is only referenced by the Java heap - this is larger than 1
     * since native code sometimes special cases for low refcounts.
     */
    public static final long MANAGED_REFCNT = 10;

    public static final long IMMORTAL_REFCNT = 0xFFFFFFFFL; // from include/object.h

    private Object pythonClass;

    private long nativePointer = UNINITIALIZED;
    /**
     * Either a pinned companion or the reference managing an off-heap companion's lifetime.
     * Full replacement structures use PythonObjectReference on both backends.
     */
    private Object nativeCompanion;

    public final PythonObjectReference getNativeObjectReference() {
        // Full off-heap replacements also use references when pinned companions are enabled.
        assert !USE_PINNED_NATIVE_COMPANIONS || !HandlePointerConverter.pointsToPyHandleSpace(nativePointer);
        return (PythonObjectReference) nativeCompanion;
    }

    public final void attachNativeObjectReference(PythonObjectReference reference) {
        // An off-heap replacement can be unlinked and later registered again.
        assert nativeCompanion == null || nativeCompanion instanceof PythonObjectReference;
        assert reference != null;
        nativeCompanion = reference;
    }

    public final PinnedGraalPyObject getNativeCompanion() {
        assert USE_PINNED_NATIVE_COMPANIONS;
        return (PinnedGraalPyObject) nativeCompanion;
    }

    public final void attachNativeCompanion(PinnedGraalPyObject companion) {
        assert nativeCompanion == null && companion != null;
        nativeCompanion = companion;
    }

    @SuppressWarnings("this-escape") // escapes in the assertion
    public PythonObject(Object pythonClass, Shape instanceShape) {
        super(instanceShape);
        assert pythonClass != null;
        assert !PGuards.isPythonClass(getShape().getDynamicType()) || IsSameTypeNode.executeUncached(getShape().getDynamicType(), pythonClass) : getShape().getDynamicType() + " vs " + pythonClass;
        this.pythonClass = pythonClass;
    }

    public void setDict(Node inliningTarget, HiddenAttr.WriteNode writeNode, PDict dict) {
        writeNode.execute(inliningTarget, this, HiddenAttr.DICT, dict);
    }

    /**
     * For use in assertions only. The uncached dictionary lookup requires detailed assertions.
     */
    public boolean checkDictFlags() {
        return !PythonOptions.detailedAssertionsEnabled() || checkDictFlags(GetDictIfExistsNode.getDictUncached(this));
    }

    /**
     * For use in assertions only, when the dictionary is already known.
     */
    public boolean checkDictFlags(PDict dict) {
        assert dict == null || hasShapeFlag(HAS_DICT);
        assert (dict == null || dict.getDictStorage() instanceof DynamicObjectStorage domStorage && domStorage.getStore() == this) || hasShapeFlag(HAS_MATERIALIZED_DICT);
        return true;
    }

    private boolean hasShapeFlag(int flag) {
        return (GetShapeFlagsNode.getUncached().execute(this) & flag) != 0;
    }

    @NeverDefault
    public final Object getPythonClass() {
        return pythonClass;
    }

    public final void setPythonClass(Object pythonClass) {
        assert getShape().getDynamicType() == PNone.NO_VALUE;
        assert PGuards.isPythonClass(pythonClass);
        this.pythonClass = pythonClass;
    }

    @TruffleBoundary
    public final Object getAttribute(TruffleString key) {
        return DynamicObject.GetNode.getUncached().execute(this, key, PNone.NO_VALUE);
    }

    @TruffleBoundary
    public void setAttribute(TruffleString name, Object value) {
        CompilerAsserts.neverPartOfCompilation();
        DynamicObject.PutNode.getUncached().execute(this, name, assertNoJavaString(value));
    }

    @TruffleBoundary
    public List<TruffleString> getAttributeNames() {
        ArrayList<TruffleString> keyList = new ArrayList<>();
        for (Object o : getShape().getKeyList()) {
            if (o instanceof TruffleString && DynamicObject.GetNode.getUncached().execute(this, o, PNone.NO_VALUE) != PNone.NO_VALUE) {
                keyList.add((TruffleString) o);
            }
        }
        return keyList;
    }

    @Override
    public int compareTo(Object o) {
        return this == o ? 0 : 1;
    }

    /**
     * Important: toString can be called from arbitrary locations, so it cannot do anything that may
     * execute Python code or rely on a context being available.
     *
     * The Python-level string representation functionality always needs to be implemented as
     * __repr__/__str__ builtins (which in turn can call toString if this already implements the
     * correct behavior).
     */
    @Override
    public String toString() {
        String className = "unknown";
        if (pythonClass instanceof PythonManagedClass managedClass) {
            className = managedClass.getQualName().toJavaStringUncached();
        } else if (pythonClass instanceof PythonBuiltinClassType pbct) {
            className = pbct.getName().toJavaStringUncached();
        } else if (PGuards.isNativeClass(pythonClass)) {
            className = "native";
        }
        return "<" + className + " object at 0x" + Integer.toHexString(hashCode()) + ">";
    }

    /* needed for some guards in exported messages of subclasses */
    public static int getCallSiteInlineCacheMaxDepth() {
        return PythonOptions.getCallSiteInlineCacheMaxDepth();
    }

    public final long getNativePointer() {
        return nativePointer;
    }

    public final void setNativePointer(long nativePointer) {
        assert nativePointer != UNINITIALIZED;
        // we should set the pointer just once
        assert this.nativePointer == UNINITIALIZED || this.nativePointer == nativePointer;
        this.nativePointer = nativePointer;
    }

    public final void clearNativePointer() {
        this.nativePointer = UNINITIALIZED;
    }

    @InliningCutoff
    public final boolean isNative() {
        return nativePointer != UNINITIALIZED;
    }

    public final long getRefCount() {
        if (isNative()) {
            return CApiTransitions.readNativeRefCount(HandlePointerConverter.pointerToStub(nativePointer));
        }
        return MANAGED_REFCNT;
    }

    public final long incRef() {
        assert isNative();
        long pointer = HandlePointerConverter.pointerToStub(nativePointer);
        long refCount = CApiTransitions.readNativeRefCount(pointer);
        assert NativeCompanions.get().verifyRefcount(getNativePointer(), refCount);
        assert refCount >= MANAGED_REFCNT : "invalid refcnt " + refCount + " during incRef in " + Long.toHexString(nativePointer);
        if (refCount != IMMORTAL_REFCNT) {
            CApiTransitions.writeNativeRefCount(pointer, refCount + 1);
            assert NativeCompanions.get().verifyRefcount(getNativePointer(), refCount + 1);
            return refCount + 1;
        }
        return IMMORTAL_REFCNT;
    }

    public final long decRef() {
        assert isNative();
        long pointer = HandlePointerConverter.pointerToStub(nativePointer);
        long refCount = CApiTransitions.readNativeRefCount(pointer);
        assert NativeCompanions.get().verifyRefcount(getNativePointer(), refCount);
        if (refCount != IMMORTAL_REFCNT) {
            long updatedRefCount = refCount - 1;
            CApiTransitions.writeNativeRefCount(pointer, updatedRefCount);
            assert updatedRefCount >= MANAGED_REFCNT : "invalid refcnt " + updatedRefCount + " during decRef in " + Long.toHexString(nativePointer);
            assert NativeCompanions.get().verifyRefcount(getNativePointer(), updatedRefCount);
            return updatedRefCount;
        }
        return refCount;
    }
}
