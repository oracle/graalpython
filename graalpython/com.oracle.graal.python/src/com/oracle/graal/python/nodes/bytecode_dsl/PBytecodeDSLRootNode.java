/*
 * Copyright (c) 2024, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.nodes.bytecode_dsl;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.GeneratorExit;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.SystemError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.TypeError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.ValueError;
import static com.oracle.graal.python.builtins.modules.TypingModuleBuiltins.T_GENERIC_ALIAS;
import static com.oracle.graal.python.nodes.BuiltinNames.T_EXCEPTION_GROUP;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___ANNOTATIONS__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___DOC__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T___AENTER__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T___AEXIT__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T___ENTER__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T___EXIT__;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.AssertionError;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.KeyError;
import static com.oracle.graal.python.util.PythonUtils.checkAssumption;
import static com.oracle.graal.python.util.PythonUtils.isInterned;
import static com.oracle.graal.python.util.PythonUtils.shouldInternConstant;
import static com.oracle.graal.python.util.PythonUtils.tsLiteral;
import static com.oracle.truffle.api.CompilerDirectives.shouldNotReachHere;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.modules.MarshalModuleBuiltins;
import com.oracle.graal.python.builtins.modules.TypingModuleBuiltins.CallTypingFuncObjectNode;
import com.oracle.graal.python.builtins.modules.TypingModuleBuiltins.UnpackTypeVarTuplesNode;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.asyncio.GetAwaitableNode;
import com.oracle.graal.python.builtins.objects.asyncio.PAsyncGenWrappedValue;
import com.oracle.graal.python.builtins.objects.cell.CellBuiltins;
import com.oracle.graal.python.builtins.objects.cell.PCell;
import com.oracle.graal.python.builtins.objects.code.PCode;
import com.oracle.graal.python.builtins.objects.common.DynamicObjectStorage;
import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.SetItemNode;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.IndexNodes.NormalizeIndexWithBoundsCheckNode;
import com.oracle.graal.python.builtins.objects.common.ObjectHashMap;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes.GetItemScalarNode;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes.SequenceStorageSqItemNode;
import com.oracle.graal.python.builtins.objects.dict.DictNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.exception.BaseExceptionGroupBuiltins;
import com.oracle.graal.python.builtins.objects.exception.ChainExceptionsNode;
import com.oracle.graal.python.builtins.objects.exception.ExceptionNodes;
import com.oracle.graal.python.builtins.objects.exception.PBaseException;
import com.oracle.graal.python.builtins.objects.exception.PBaseExceptionGroup;
import com.oracle.graal.python.builtins.objects.frame.PFrame;
import com.oracle.graal.python.builtins.objects.function.PArguments;
import com.oracle.graal.python.builtins.objects.function.PBuiltinFunction;
import com.oracle.graal.python.builtins.objects.function.PFunction;
import com.oracle.graal.python.builtins.objects.function.PKeyword;
import com.oracle.graal.python.builtins.objects.function.Signature;
import com.oracle.graal.python.builtins.objects.generator.CommonGeneratorBuiltins;
import com.oracle.graal.python.builtins.objects.generator.PGenerator;
import com.oracle.graal.python.builtins.objects.getsetdescriptor.DescriptorBuiltins.GetOrCreateIndexedSlots;
import com.oracle.graal.python.builtins.objects.getsetdescriptor.GetSetDescriptor;
import com.oracle.graal.python.builtins.objects.getsetdescriptor.IndexedSlotDescriptor;
import com.oracle.graal.python.builtins.objects.iterator.PDoubleSequenceIterator;
import com.oracle.graal.python.builtins.objects.iterator.PIntRangeIterator;
import com.oracle.graal.python.builtins.objects.iterator.PIntegerIterator;
import com.oracle.graal.python.builtins.objects.iterator.PIntegerSequenceIterator;
import com.oracle.graal.python.builtins.objects.iterator.PLongRangeIterator;
import com.oracle.graal.python.builtins.objects.iterator.PLongSequenceIterator;
import com.oracle.graal.python.builtins.objects.iterator.PObjectSequenceIterator;
import com.oracle.graal.python.builtins.objects.list.PList;
import com.oracle.graal.python.builtins.objects.method.PBuiltinMethod;
import com.oracle.graal.python.builtins.objects.method.PDecoratedMethod;
import com.oracle.graal.python.builtins.objects.method.PMethod;
import com.oracle.graal.python.builtins.objects.module.ModuleBuiltins;
import com.oracle.graal.python.builtins.objects.module.PythonModule;
import com.oracle.graal.python.builtins.objects.object.ObjectBuiltins;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.property.PProperty;
import com.oracle.graal.python.builtins.objects.set.PFrozenSet;
import com.oracle.graal.python.builtins.objects.set.PSet;
import com.oracle.graal.python.builtins.objects.set.SetNodes;
import com.oracle.graal.python.builtins.objects.slice.PIntSlice;
import com.oracle.graal.python.builtins.objects.slice.PSlice;
import com.oracle.graal.python.builtins.objects.slice.SliceNodes;
import com.oracle.graal.python.builtins.objects.superobject.SuperObject;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.builtins.objects.tuple.PTupleGetter;
import com.oracle.graal.python.builtins.objects.type.PythonBuiltinClass;
import com.oracle.graal.python.builtins.objects.type.PythonClass;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.TpSlots.GetObjectSlotsNode;
import com.oracle.graal.python.builtins.objects.type.TpSlots.GetPythonObjectSlotsNode;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlot;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotDescrGet.CallSlotDescrGet;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotDescrSet;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotGetAttr.CallSlotGetAttrNode;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlotIterNext.CallSlotTpIterNextNode;
import com.oracle.graal.python.builtins.objects.typing.PTypeAliasType;
import com.oracle.graal.python.compiler.MakeTypeParamKind;
import com.oracle.graal.python.compiler.ParserCallbacksImpl;
import com.oracle.graal.python.lib.IteratorExhausted;
import com.oracle.graal.python.lib.PyGenFetchStopIterationValue;
import com.oracle.graal.python.lib.PyIterCheckNode;
import com.oracle.graal.python.lib.PyIterNextNode;
import com.oracle.graal.python.lib.PyNumberAddNode;
import com.oracle.graal.python.lib.PyNumberAndNode;
import com.oracle.graal.python.lib.PyNumberFloorDivideNode;
import com.oracle.graal.python.lib.PyNumberInPlaceAddNode;
import com.oracle.graal.python.lib.PyNumberInPlaceAndNode;
import com.oracle.graal.python.lib.PyNumberInPlaceFloorDivideNode;
import com.oracle.graal.python.lib.PyNumberInPlaceLshiftNode;
import com.oracle.graal.python.lib.PyNumberInPlaceMatrixMultiplyNode;
import com.oracle.graal.python.lib.PyNumberInPlaceMultiplyNode;
import com.oracle.graal.python.lib.PyNumberInPlaceOrNode;
import com.oracle.graal.python.lib.PyNumberInPlacePowerNode;
import com.oracle.graal.python.lib.PyNumberInPlaceRemainderNode;
import com.oracle.graal.python.lib.PyNumberInPlaceRshiftNode;
import com.oracle.graal.python.lib.PyNumberInPlaceSubtractNode;
import com.oracle.graal.python.lib.PyNumberInPlaceTrueDivideNode;
import com.oracle.graal.python.lib.PyNumberInPlaceXorNode;
import com.oracle.graal.python.lib.PyNumberInvertNode;
import com.oracle.graal.python.lib.PyNumberLshiftNode;
import com.oracle.graal.python.lib.PyNumberMatrixMultiplyNode;
import com.oracle.graal.python.lib.PyNumberMultiplyNode;
import com.oracle.graal.python.lib.PyNumberNegativeNode;
import com.oracle.graal.python.lib.PyNumberOrNode;
import com.oracle.graal.python.lib.PyNumberPositiveNode;
import com.oracle.graal.python.lib.PyNumberPowerNode;
import com.oracle.graal.python.lib.PyNumberRemainderNode;
import com.oracle.graal.python.lib.PyNumberRshiftNode;
import com.oracle.graal.python.lib.PyNumberSubtractNode;
import com.oracle.graal.python.lib.PyNumberTrueDivideNode;
import com.oracle.graal.python.lib.PyNumberXorNode;
import com.oracle.graal.python.lib.PyObjectAsciiAsObjectNode;
import com.oracle.graal.python.lib.PyObjectCallMethodObjArgs;
import com.oracle.graal.python.lib.PyObjectDelItem;
import com.oracle.graal.python.lib.PyObjectFormat;
import com.oracle.graal.python.lib.PyObjectFunctionStr;
import com.oracle.graal.python.lib.PyObjectGetAttr;
import com.oracle.graal.python.lib.PyObjectGetItem;
import com.oracle.graal.python.lib.PyObjectGetItem.PyObjectGetItemOrNull;
import com.oracle.graal.python.lib.PyObjectGetIter;
import com.oracle.graal.python.lib.PyObjectGetMethod;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.lib.PyObjectIsNotTrueNode;
import com.oracle.graal.python.lib.PyObjectIsTrueNode;
import com.oracle.graal.python.lib.PyObjectLookupAttr;
import com.oracle.graal.python.lib.PyObjectReprAsObjectNode;
import com.oracle.graal.python.lib.PyObjectRichCompare.GenericRichCompare;
import com.oracle.graal.python.lib.PyObjectSetAttr;
import com.oracle.graal.python.lib.PyObjectSetAttrO;
import com.oracle.graal.python.lib.PyObjectSetItem;
import com.oracle.graal.python.lib.PyObjectSizeNode;
import com.oracle.graal.python.lib.PyObjectStrAsObjectNode;
import com.oracle.graal.python.lib.PySequenceContainsNode;
import com.oracle.graal.python.lib.PyTupleCheckNode;
import com.oracle.graal.python.lib.RichCmpOp;
import com.oracle.graal.python.nodes.BuiltinNames;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.PRootNode;
import com.oracle.graal.python.nodes.StringLiterals;
import com.oracle.graal.python.nodes.WriteUnraisableNode;
import com.oracle.graal.python.nodes.argument.keywords.ConcatDictToStorageNode;
import com.oracle.graal.python.nodes.argument.keywords.ExpandKeywordStarargsNode;
import com.oracle.graal.python.nodes.argument.keywords.NonMappingException;
import com.oracle.graal.python.nodes.argument.keywords.SameDictKeyException;
import com.oracle.graal.python.nodes.attributes.GetFixedAttributeNode;
import com.oracle.graal.python.nodes.attributes.LookupAttributeInMRONode;
import com.oracle.graal.python.nodes.attributes.ReadAttributeFromPythonObjectNode;
import com.oracle.graal.python.nodes.builtins.ListNodes;
import com.oracle.graal.python.nodes.builtins.TupleNodes.ConstructTupleNode;
import com.oracle.graal.python.nodes.bytecode.CopyDictWithoutKeysNode;
import com.oracle.graal.python.nodes.bytecode.GetAIterNode;
import com.oracle.graal.python.nodes.bytecode.GetANextNode;
import com.oracle.graal.python.nodes.bytecode.GetSendValueNode;
import com.oracle.graal.python.nodes.bytecode.GetTPFlagsNode;
import com.oracle.graal.python.nodes.bytecode.GetYieldFromIterNode;
import com.oracle.graal.python.nodes.bytecode.ImportFromNode;
import com.oracle.graal.python.nodes.bytecode.ImportNode;
import com.oracle.graal.python.nodes.bytecode.ImportStarNode;
import com.oracle.graal.python.nodes.bytecode.MatchClassNode;
import com.oracle.graal.python.nodes.bytecode.MatchKeysNode;
import com.oracle.graal.python.nodes.bytecode.PrintExprNode;
import com.oracle.graal.python.nodes.bytecode.RaiseNode;
import com.oracle.graal.python.nodes.bytecode.SetupAnnotationsNode;
import com.oracle.graal.python.nodes.call.BoundDescriptor;
import com.oracle.graal.python.nodes.call.CallDispatchers;
import com.oracle.graal.python.nodes.call.CallDispatchers.FunctionDirectInvokeNode;
import com.oracle.graal.python.nodes.call.CallDispatchers.FunctionIndirectInvokeNode;
import com.oracle.graal.python.nodes.call.CallNode;
import com.oracle.graal.python.nodes.call.special.AbstractCallMethodNode;
import com.oracle.graal.python.nodes.call.special.CallBinaryMethodNode;
import com.oracle.graal.python.nodes.call.special.CallQuaternaryMethodNode;
import com.oracle.graal.python.nodes.call.special.CallTernaryMethodNode;
import com.oracle.graal.python.nodes.call.special.CallUnaryMethodNode;
import com.oracle.graal.python.nodes.call.special.LookupSpecialMethodNode;
import com.oracle.graal.python.nodes.call.special.MaybeBindDescriptorNode;
import com.oracle.graal.python.nodes.classes.IsSubtypeNode;
import com.oracle.graal.python.nodes.exception.EncapsulateExceptionGroupNode;
import com.oracle.graal.python.nodes.exception.ExceptMatchNode;
import com.oracle.graal.python.nodes.exception.HandleExceptionsInHandlerNode;
import com.oracle.graal.python.nodes.exception.ValidExceptionNode;
import com.oracle.graal.python.nodes.frame.DeleteGlobalNode;
import com.oracle.graal.python.nodes.frame.MaterializeFrameNode;
import com.oracle.graal.python.nodes.frame.ReadBuiltinNode;
import com.oracle.graal.python.nodes.frame.ReadFromLocalsNode;
import com.oracle.graal.python.nodes.frame.ReadGlobalOrBuiltinNode;
import com.oracle.graal.python.nodes.frame.WriteGlobalNode;
import com.oracle.graal.python.nodes.frame.WriteNameNode;
import com.oracle.graal.python.nodes.object.BuiltinClassProfiles.IsBuiltinClassExactProfile;
import com.oracle.graal.python.nodes.object.BuiltinClassProfiles.IsBuiltinObjectProfile;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.nodes.object.GetClassNode.GetPythonObjectClassNode;
import com.oracle.graal.python.nodes.object.IsForeignObjectNode;
import com.oracle.graal.python.nodes.object.IsNode;
import com.oracle.graal.python.nodes.util.CannotCastException;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.nodes.util.ExceptionStateNodes;
import com.oracle.graal.python.nodes.util.LazyInteropLibrary;
import com.oracle.graal.python.runtime.ExecutionContext.CalleeContext;
import com.oracle.graal.python.runtime.IndirectCallData.BoundaryCallData;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonContext.ProfileEvent;
import com.oracle.graal.python.runtime.PythonContext.PythonThreadState;
import com.oracle.graal.python.runtime.PythonContext.TraceEvent;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.exception.ExceptionUtils;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.PSequence;
import com.oracle.graal.python.runtime.sequence.PTupleListBase;
import com.oracle.graal.python.runtime.sequence.storage.BoolSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.DoubleSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.IntSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.LongSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.ObjectSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.util.ArrayBuilder;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.Assumption;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.CompilationFinal;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.Truffle;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.bytecode.BytecodeFrame;
import com.oracle.truffle.api.bytecode.BytecodeLocation;
import com.oracle.truffle.api.bytecode.BytecodeNode;
import com.oracle.truffle.api.bytecode.BytecodeRootNode;
import com.oracle.truffle.api.bytecode.BytecodeVersion;
import com.oracle.truffle.api.bytecode.ConstantOperand;
import com.oracle.truffle.api.bytecode.ContinuationResult;
import com.oracle.truffle.api.bytecode.ContinuationRootNode;
import com.oracle.truffle.api.bytecode.EpilogExceptional;
import com.oracle.truffle.api.bytecode.EpilogReturn;
import com.oracle.truffle.api.bytecode.ForceQuickening;
import com.oracle.truffle.api.bytecode.GenerateBytecode;
import com.oracle.truffle.api.bytecode.Instruction;
import com.oracle.truffle.api.bytecode.Instrumentation;
import com.oracle.truffle.api.bytecode.LocalAccessor;
import com.oracle.truffle.api.bytecode.LocalRangeAccessor;
import com.oracle.truffle.api.bytecode.Operation;
import com.oracle.truffle.api.bytecode.OperationProxy;
import com.oracle.truffle.api.bytecode.Prolog;
import com.oracle.truffle.api.bytecode.ShortCircuitOperation;
import com.oracle.truffle.api.bytecode.ShortCircuitOperation.Operator;
import com.oracle.truffle.api.bytecode.StoreBytecodeIndex;
import com.oracle.truffle.api.bytecode.Variadic;
import com.oracle.truffle.api.bytecode.Yield;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.Idempotent;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.NonIdempotent;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.exception.AbstractTruffleException;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.frame.FrameDescriptor;
import com.oracle.truffle.api.frame.MaterializedFrame;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.nodes.DirectCallNode;
import com.oracle.truffle.api.nodes.ExplodeLoop;
import com.oracle.truffle.api.nodes.InvalidAssumptionException;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.nodes.RootNode;
import com.oracle.truffle.api.nodes.SlowPathException;
import com.oracle.truffle.api.nodes.UnexpectedResultException;
import com.oracle.truffle.api.object.DynamicObject;
import com.oracle.truffle.api.object.PropertyGetter;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.source.Source;
import com.oracle.truffle.api.source.SourceSection;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleString.CodePointAtIndexUTF32Node;
import com.oracle.truffle.api.strings.TruffleString.CodePointLengthNode;
import com.oracle.truffle.api.strings.TruffleStringBuilder;
import com.oracle.truffle.api.strings.TruffleStringBuilderUTF32;

@GenerateBytecode(version = BytecodeVersion.V2, //
                languageClass = PythonLanguage.class, //
                sourceContentSupplier = "loadSourceContent", //
                illegalLocalException = PException.class, //
                illegalLocalExceptionFactory = "raiseUnboundLocalException", //
                enableBlockScoping = false, //
                enableYield = true, //
                enableSerialization = true, //
                enableTagInstrumentation = true, //
                boxingEliminationTypes = {int.class}, //
                tagTreeNodeLibrary = PTagTreeNodeExports.class, //
                // Exception dispatch stores the throwing BCI before invoking exception hooks.
                // Operations store eagerly for callbacks that can observe their live location.
                // We deliberately allow a stale BCI in reference-queue finalizers and in callbacks
                // during lazy native type initialization in SuperCall or native exception handling.
                storeBytecodeIndexInFrame = true, //
                defaultUncachedThreshold = "4", //
                enableUncachedInterpreter = true, //
                enableTailCallHandlers = true)
@OperationProxy(PyNumberSubtractNode.class)
@OperationProxy(PyNumberTrueDivideNode.class)
@OperationProxy(PyNumberFloorDivideNode.class)
@OperationProxy(PyNumberRemainderNode.class)
@OperationProxy(PyNumberLshiftNode.class)
@OperationProxy(PyNumberRshiftNode.class)
@OperationProxy(PyNumberAndNode.class)
@OperationProxy(PyNumberOrNode.class)
@OperationProxy(PyNumberXorNode.class)
@OperationProxy(PyNumberMatrixMultiplyNode.class)
@OperationProxy(PyNumberMultiplyNode.class)
@OperationProxy(PyNumberAddNode.class)
@OperationProxy(PyNumberPositiveNode.class)
@OperationProxy(PyNumberNegativeNode.class)
@OperationProxy(PyNumberInvertNode.class)
@OperationProxy(PyNumberInPlaceAddNode.class)
@OperationProxy(PyNumberInPlaceSubtractNode.class)
@OperationProxy(PyNumberInPlaceMultiplyNode.class)
@OperationProxy(PyNumberInPlaceTrueDivideNode.class)
@OperationProxy(PyNumberInPlaceFloorDivideNode.class)
@OperationProxy(PyNumberInPlaceRemainderNode.class)
@OperationProxy(PyNumberInPlaceMatrixMultiplyNode.class)
@OperationProxy(PyNumberInPlaceAndNode.class)
@OperationProxy(PyNumberInPlaceOrNode.class)
@OperationProxy(PyNumberInPlaceXorNode.class)
@OperationProxy(PyNumberInPlaceLshiftNode.class)
@OperationProxy(PyNumberInPlaceRshiftNode.class)
@OperationProxy(IsNode.class)
@OperationProxy(value = PyObjectFormat.class, name = "Format")
@OperationProxy(ExceptMatchNode.class)
@OperationProxy(value = HandleExceptionsInHandlerNode.class, forceCached = true)
@OperationProxy(value = EncapsulateExceptionGroupNode.class, forceCached = true)
@OperationProxy(GetYieldFromIterNode.class)
@OperationProxy(GetAwaitableNode.class)
@OperationProxy(SetupAnnotationsNode.class)
@OperationProxy(GetAIterNode.class)
@OperationProxy(GetANextNode.class)
@OperationProxy(CallUnaryMethodNode.class)
@OperationProxy(CallBinaryMethodNode.class)
@OperationProxy(CallTernaryMethodNode.class)
@OperationProxy(CallQuaternaryMethodNode.class)
@OperationProxy(value = ReadGlobalOrBuiltinNode.class, name = "ReadGlobal")
@OperationProxy(value = CopyDictWithoutKeysNode.class, name = "CopyDictWithoutKeys")
@OperationProxy(value = PyObjectIsTrueNode.class, name = "Yes")
@OperationProxy(value = PyObjectIsNotTrueNode.class, name = "Not")
@OperationProxy(value = ListNodes.PListAppendNode.class, name = "ListAppend")
@OperationProxy(value = SetNodes.AddNode.class, name = "SetAdd")
@ShortCircuitOperation(name = "BoolAnd", booleanConverter = PyObjectIsTrueNode.class, operator = Operator.AND_RETURN_VALUE)
@ShortCircuitOperation(name = "BoolOr", booleanConverter = PyObjectIsTrueNode.class, operator = Operator.OR_RETURN_VALUE)
@ShortCircuitOperation(name = "PrimitiveBoolAnd", operator = Operator.AND_RETURN_VALUE)
public abstract class PBytecodeDSLRootNode extends PRootNode implements BytecodeRootNode {
    private static final BytecodeConfig TRACE_AND_PROFILE_CONFIG = PBytecodeDSLRootNodeGen.newConfigBuilder().//
                    addInstrumentation(TraceOrProfileCall.class).//
                    addInstrumentation(TraceLine.class).//
                    addInstrumentation(TraceLineAtLoopHeader.class).//
                    addInstrumentation(ClearTraceLine.class).//
                    addInstrumentation(InstrumentCallable.class).//
                    addInstrumentation(InstrumentCall.class).//
                    addInstrumentation(InstrumentCallReturn.class).//
                    addInstrumentation(TraceOrProfileReturn.class).//
                    addInstrumentation(TraceLineWithArgument.class).//
                    addInstrumentation(EnterInstrumentedRoot.class).//
                    addInstrumentation(ResumeYieldGenerator.class).//
                    addInstrumentation(TraceYieldValue.class).//
                    addInstrumentation(ResumeInstrumentedYield.class).//
                    build();

    @Child private transient CalleeContext calleeContext = CalleeContext.create();
    @Child private transient ExceptionStateNodes.GetCaughtExceptionNode getCaughtExceptionNode;
    @Child private transient ChainExceptionsNode chainExceptionsNode;

    private static final class TracingNodes extends Node {
        @Child MaterializeFrameNode materializeFrameNode = MaterializeFrameNode.create();
        @Child CallNode tracingCallNode = CallNode.create();
        @Child CallNode profilingCallNode = CallNode.create();
    }

    // Not a child of this root, adopted by the BytecodeNode
    @CompilationFinal private transient TracingNodes tracingNodes;

    // These fields are effectively final, but can only be set after construction.
    @CompilationFinal protected transient BytecodeDSLCodeUnit co;
    @CompilationFinal protected transient Signature signature;
    @CompilationFinal protected transient int selfIndex;
    @CompilationFinal protected transient int classcellIndex;
    @CompilationFinal protected transient int instrumentationDataIndex;
    @CompilationFinal protected transient int yieldFromGeneratorIndex = -1;
    @CompilationFinal protected transient int maxProfileCEventStackSize;
    @CompilationFinal(dimensions = 1) protected transient Assumption[] cellEffectivelyFinalAssumptions;

    private transient Map<BytecodeDSLCodeUnit, PBytecodeDSLRootNode> childRootNodes;

    /*
     * We don't want to store the assumption in MakeFunction node to be able to have an uncached
     * version of it. So we put it into the root of the function that MakeFunction is creating.
     */
    private final transient AtomicReference<Assumption> functionCodeFinalAssumption = new AtomicReference<>();

    private transient boolean pythonInternal;
    @CompilationFinal private transient boolean internal;

    // For deferred deprecation warnings
    @CompilationFinal private transient ParserCallbacksImpl parserErrorCallback;

    @SuppressWarnings("this-escape")
    protected PBytecodeDSLRootNode(PythonLanguage language, FrameDescriptor.Builder frameDescriptorBuilder) {
        super(language, frameDescriptorBuilder.info(new BytecodeDSLFrameInfo()).build());
        ((BytecodeDSLFrameInfo) getFrameDescriptor().getInfo()).setRootNode(this);
    }

    public static Source loadSourceContent(PythonLanguage language, Source sourceWithoutContent) {
        return language.getOrCreateSourceWithContent(sourceWithoutContent);
    }

    public static PBytecodeDSLRootNode cast(RootNode root) {
        return PBytecodeDSLRootNodeGen.BYTECODE.cast(root);
    }

    public static PBytecodeDSLRootNode createBadOpcode(PythonLanguage language, TruffleString name) {
        BytecodeDSLCodeUnit.BytecodeSupplier supplier = new BytecodeDSLCodeUnit.BytecodeSupplier() {
            @Override
            public PBytecodeDSLRootNode createRootNode(PythonLanguage rootLanguage) {
                return PBytecodeDSLRootNodeGen.create(rootLanguage, BytecodeConfig.DEFAULT, b -> {
                    b.beginRoot();
                    // Reserve the local used by exception tracing and profiling.
                    b.createLocal();
                    b.emitEnterInstrumentedRoot();
                    b.beginRaise();
                    b.beginCallUnaryMethod();
                    b.emitLoadConstant(SystemError);
                    b.emitLoadConstant(ErrorMessages.UNKNOWN_OPCODE);
                    b.endCallUnaryMethod();
                    b.emitLoadConstant(PNone.NO_VALUE);
                    b.endRaise();
                    b.endRoot();
                }).getNode(0);
            }

            @Override
            public SerializedBytecode createSerializedBytecode(PythonLanguage rootLanguage) {
                try {
                    var nodes = createRootNode(rootLanguage).getRootNodes();
                    var serializer = new MarshalModuleBuiltins.PBytecodeDSLSerializer(rootLanguage);
                    ByteArrayOutputStream builderBytes = new ByteArrayOutputStream();
                    nodes.serializeBuilderBytecode(new DataOutputStream(builderBytes), serializer);
                    ByteArrayOutputStream executionBytes = new ByteArrayOutputStream();
                    nodes.serializeExecutionBytecode(new DataOutputStream(executionBytes), BytecodeDSLCodeUnit.INITIAL_BYTECODE_CONFIG, serializer);
                    return new SerializedBytecode(builderBytes.toByteArray(), executionBytes.toByteArray());
                } catch (IOException e) {
                    throw shouldNotReachHere(e);
                }
            }
        };
        BytecodeDSLCodeUnit code = new BytecodeDSLCodeUnit(name, name, 0, 0, 0, 0,
                        PythonUtils.EMPTY_TRUFFLESTRING_ARRAY, PythonUtils.EMPTY_TRUFFLESTRING_ARRAY,
                        PythonUtils.EMPTY_TRUFFLESTRING_ARRAY, PythonUtils.EMPTY_TRUFFLESTRING_ARRAY,
                        PythonUtils.EMPTY_OBJECT_ARRAY, 1, 0, 1, 0, -1, -1, -1, 0, 0, supplier);
        PBytecodeDSLRootNode root = code.createRootNode(language, false);
        // Preserve the empty co_code of these placeholder code objects.
        root.setCode(PythonUtils.EMPTY_BYTE_ARRAY);
        return root;
    }

    @TruffleBoundary
    public static void updateAllToTracingConfig(PythonLanguage language) {
        PBytecodeDSLRootNodeGen.BYTECODE.update(language, BytecodeConfig.WITH_SOURCE);
        PBytecodeDSLRootNodeGen.BYTECODE.update(language, TRACE_AND_PROFILE_CONFIG);
    }

    @Override
    @TruffleBoundary
    protected void prepareForInstrumentation(Set<Class<?>> materializedTags) {
        super.prepareForInstrumentation(materializedTags);
        for (Object constant : co.constants) {
            if (constant instanceof BytecodeDSLCodeUnit codeUnit) {
                PBytecodeDSLRootNode rootNode = getOrCreateChildRootNode(codeUnit);
                rootNode.getCallTarget();
            }
        }
    }

    public final PythonLanguage getLanguage() {
        return getLanguage(PythonLanguage.class);
    }

    @TruffleBoundary
    public final synchronized PBytecodeDSLRootNode getOrCreateChildRootNode(BytecodeDSLCodeUnit codeUnit) {
        if (childRootNodes == null) {
            childRootNodes = new HashMap<>();
        }
        return childRootNodes.computeIfAbsent(codeUnit, unit -> unit.createRootNode(getLanguage(), isInternal()));
    }

    public void setMetadata(BytecodeDSLCodeUnit co, ParserCallbacksImpl parserErrorCallback, boolean internal) {
        CompilerDirectives.transferToInterpreterAndInvalidate();
        this.co = co;
        this.signature = co.computeSignature();
        this.classcellIndex = co.classcellIndex;
        this.selfIndex = co.selfIndex;
        this.internal = internal;
        this.parserErrorCallback = parserErrorCallback;
        if (co.cellvars.length > 0) {
            this.cellEffectivelyFinalAssumptions = new Assumption[co.cellvars.length];
            for (int i = 0; i < co.cellvars.length; i++) {
                cellEffectivelyFinalAssumptions[i] = Truffle.getRuntime().createAssumption("cell is effectively final");
            }
        }
        instrumentationDataIndex = co.instrumentationDataIndex;
        yieldFromGeneratorIndex = co.yieldFromGeneratorIndex;
        maxProfileCEventStackSize = co.maxProfileCEventStackSize;
        PythonOptions.setUncachedInterpreterThreshold(getLanguage(), getBytecodeNode());
    }

    @Override
    public final boolean isInternal() {
        return internal;
    }

    @Override
    public final boolean isPythonInternal() {
        return pythonInternal;
    }

    public final void setPythonInternal(boolean pythonInternal) {
        this.pythonInternal = pythonInternal;
    }

    public final void triggerDeferredDeprecationWarnings() {
        if (parserErrorCallback != null) {
            parserErrorCallback.triggerDeprecationWarnings();
        }
    }

    @Override
    public String toString() {
        return "<bytecode " + co.qualname + " at " + Integer.toHexString(hashCode()) + ">";
    }

    @Prolog(storeBytecodeIndex = false)
    public static final class EnterCalleeContext {
        @Specialization
        public static void doEnter(VirtualFrame frame,
                        @Bind PBytecodeDSLRootNode root) {
            assert PArguments.getFunctionOrCodeObject(frame) != null;
            root.calleeContext.enter(frame, root);
        }
    }

    private InstrumentationData getInstrumentationData(VirtualFrame frame, BytecodeNode bytecode) {
        InstrumentationData current = (InstrumentationData) getLocalValueOrNull(bytecode, frame, instrumentationDataIndex);
        if (current == null) {
            // This should only happen when this root was on stack when the config was updated. It
            // should have been deoptimized anyway when the stack was unwound back to it.
            CompilerDirectives.transferToInterpreterAndInvalidate();
            current = new InstrumentationData(maxProfileCEventStackSize);
            bytecode.setLocalValue(0, frame, instrumentationDataIndex, current);
        }
        return current;
    }

    private void resetInstrumentationData(VirtualFrame frame, BytecodeNode bytecode) {
        InstrumentationData current = (InstrumentationData) getLocalValueOrNull(bytecode, frame, instrumentationDataIndex);
        if (current == null) {
            initInstrumentationData(frame, bytecode);
        } else {
            current.reset();
        }
    }

    private void initInstrumentationData(VirtualFrame frame, BytecodeNode bytecode) {
        bytecode.setLocalValue(0, frame, instrumentationDataIndex, new InstrumentationData(maxProfileCEventStackSize));
    }

    private void resetInstrumentationDataForResume(VirtualFrame frame, BytecodeNode bytecode, int bci) {
        resetInstrumentationData(frame, bytecode);
        getInstrumentationData(frame, bytecode).setNonClearingPastLine(bciToLine(bci, bytecode));
    }

    @Instrumentation(storeBytecodeIndex = false)
    public static final class EnterInstrumentedRoot {
        @Specialization
        public static void doEnter(VirtualFrame frame,
                        @Bind PBytecodeDSLRootNode root,
                        @Bind BytecodeNode bytecode) {
            root.initInstrumentationData(frame, bytecode);
        }
    }

    @EpilogReturn(storeBytecodeIndex = true)
    public static final class EpilogForReturn {
        @Specialization
        public static Object doExit(VirtualFrame frame, Object returnValue,
                        @Bind PBytecodeDSLRootNode root,
                        @Bind BytecodeNode location) {
            if (root.needsTraceAndProfileInstrumentation()) {
                root.traceOrProfileReturn(frame, location, returnValue);
            }
            root.calleeContext.exit(frame, root, location);
            return returnValue;
        }
    }

    @EpilogExceptional(storeBytecodeIndex = true)
    public static final class EpilogForException {
        @Specialization
        public static void doExit(VirtualFrame frame, AbstractTruffleException ate,
                        @Bind PBytecodeDSLRootNode root,
                        @Bind BytecodeNode location) {
            if (ate instanceof PException pe) {
                pe.notifyAddedTracebackFrame(frame, !root.isInternal());
            }
            // We cannot use instrumentation for exceptional exit
            if (root.needsTraceAndProfileInstrumentation()) {
                root.traceOrProfileReturn(frame, location, null);
            }
            root.calleeContext.exit(frame, root, location);
        }
    }

    /**
     * Data for tracing, profiling and instrumentation. This data is stored in a dedicated frame
     * slot when instrumentation is enabled.
     *
     * <p>
     * Builtin C profile events are implemented by wrapping calls with Bytecode DSL
     * {@code @Instrumentation} operations using this structure:
     *
     * <pre>{@code
     * InstrumentCallReturn    // report C_RETURN and pop profileCEventCallables
     *     Call
     *         InstrumentCallable    // push the callable before the call consumes it
     *             callable-expression
     *         arg1-expression
     *         ...
     *         InstrumentCall        // report C_CALL and set profileCEventCallStarted
     *             argN-expression
     * }
     * </pre>
     * <p>
     * In {@code interceptTruffleException} we check whether a {@code C_CALL} is underway. If so, we
     * report the {@code C_EXCEPTION} event.
     *
     * <p>
     * A simpler implementation should be possible if GR-71168 adds support for replacing call
     * operations directly, e.g. {@code @Instrumentation(replaces = Call.class)}.
     */
    public static final class InstrumentationData {
        private int pastLine;
        // Sometimes, we need to use pastLine value after it has been cleared. Implicit returns in
        // combination with loops are one such scenario.
        private int nonClearingPastLine;
        // null entries are non-builtin calls that must still preserve nested C-call stack shape
        private final Object[] profileCEventCallables;
        private int profileCEventStackTop;
        private boolean profileCEventCallStarted;

        public InstrumentationData(int maxProfileCEventStackSize) {
            this.profileCEventCallables = new Object[maxProfileCEventStackSize];
            reset();
        }

        int getPastLine() {
            return pastLine;
        }

        void setPastLine(int pastLine) {
            this.pastLine = pastLine;
        }

        void clearPastLine() {
            this.pastLine = -1;
        }

        int getNonClearingPastLine() {
            return nonClearingPastLine;
        }

        void setNonClearingPastLine(int value) {
            nonClearingPastLine = value;
        }

        public void reset() {
            this.pastLine = -1;
            this.nonClearingPastLine = -1;
            clearProfileCEventCallableStack();
        }

        boolean hasProfileCEventCallables() {
            return profileCEventStackTop > 0;
        }

        Object exitProfileCall() {
            if (profileCEventStackTop == 0) {
                return null;
            }
            boolean callStarted = profileCEventCallStarted;
            Object result = popProfileCEventCallable();
            return callStarted ? result : null;
        }

        void pushProfileCEventCallable(Object callable) {
            assert profileCEventStackTop < profileCEventCallables.length;
            profileCEventCallables[profileCEventStackTop] = callable;
            profileCEventStackTop++;
            profileCEventCallStarted = false;
        }

        private Object popProfileCEventCallable() {
            profileCEventStackTop--;
            Object result = profileCEventCallables[profileCEventStackTop];
            profileCEventCallables[profileCEventStackTop] = null;
            profileCEventCallStarted = false;
            return result;
        }

        void startProfileCEventCall(PBytecodeDSLRootNode root, VirtualFrame frame, BytecodeNode location) {
            if (profileCEventStackTop > 0) {
                Object profileArg = profileCEventCallables[profileCEventStackTop - 1];
                profileCEventCallStarted = profileArg != null && root.profileCEvent(frame, location, profileArg, ProfileEvent.C_CALL);
            }
        }

        void clearProfileCEventCallableStack() {
            if (profileCEventCallables != null) {
                PythonUtils.fill(profileCEventCallables, 0, profileCEventStackTop, null);
            }
            profileCEventStackTop = 0;
            profileCEventCallStarted = false;
        }

        // called when we intercept an exception; report C_EXCEPTION only for a C call that actually
        // started
        void profileCEventCallablesForException(PBytecodeDSLRootNode root, VirtualFrame frame, BytecodeNode location) {
            int oldStackTop = profileCEventStackTop;
            boolean callStarted = profileCEventCallStarted;
            profileCEventStackTop = 0;
            try {
                if (callStarted && oldStackTop > 0) {
                    Object profileArg = profileCEventCallables[oldStackTop - 1];
                    if (profileArg != null) {
                        root.profileCEvent(frame, location, profileArg, ProfileEvent.C_EXCEPTION);
                    }
                }
            } finally {
                for (int i = oldStackTop - 1; i >= 0; i--) {
                    profileCEventCallables[i] = null;
                }
                profileCEventCallStarted = false;
            }
        }
    }

    @NonIdempotent
    public final boolean needsTraceAndProfileInstrumentation() {
        // We need instrumentation only if the assumption is invalid
        return !getLanguage().noTracingOrProfilingAssumption.isValid();
    }

    @NonIdempotent
    public final PythonThreadState getThreadState() {
        return PythonContext.get(this).getThreadState(getLanguage());
    }

    private TracingNodes getTracingNodes(BytecodeNode location) {
        /*
         * The TracingNodes node must be child of the BytecodeNode and not the root node, so in case
         * BytecodeNode changed, we must reinsert it
         */
        if (tracingNodes == null || tracingNodes.getParent() != location) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            tracingNodes = location.insert(new TracingNodes());
        }
        return tracingNodes;
    }

    private PFrame ensurePyFrame(VirtualFrame frame, BytecodeNode location) {
        return getTracingNodes(location).materializeFrameNode.executeOnStack(frame, location, true, 0);
    }

    @InliningCutoff
    private void invokeProfileFunction(VirtualFrame virtualFrame, BytecodeNode location, Object profileFun,
                    PythonContext.PythonThreadState threadState, PythonContext.ProfileEvent event, Object arg) {
        if (threadState.isProfiling()) {
            return;
        }
        threadState.profilingStart();
        PFrame pyFrame = ensurePyFrame(virtualFrame, location);
        try {
            Object result = getTracingNodes(location).profilingCallNode.execute(virtualFrame, profileFun, pyFrame, event.name, arg == null ? PNone.NONE : arg);
            Object realResult = result == PNone.NONE ? null : result;
            pyFrame.setLocalTraceFun(realResult);
        } catch (Throwable e) {
            threadState.setProfileFun(null, null, getLanguage());
            throw e;
        } finally {
            threadState.profilingStop();
        }
    }

    private static Object getBuiltinProfileArg(Object callable) {
        Object unwrappedCallable = unwrapBoundDescriptor(callable);
        if (isBuiltin(unwrappedCallable)) {
            return unwrappedCallable;
        }
        if (unwrappedCallable instanceof PMethod method && isBuiltin(method.getFunction())) {
            return method.getFunction();
        }
        return null;
    }

    private static Object unwrapBoundDescriptor(Object callable) {
        return callable instanceof BoundDescriptor boundDescriptor ? boundDescriptor.descriptor : callable;
    }

    private static boolean isBuiltin(Object callable) {
        return callable instanceof PBuiltinFunction || callable instanceof PBuiltinMethod;
    }

    @InliningCutoff
    private boolean profileCEvent(VirtualFrame virtualFrame, BytecodeNode location, Object arg, PythonContext.ProfileEvent event) {
        PythonThreadState threadState = getThreadState();
        Object profileFun = threadState.getProfileFun();
        if (profileFun != null && !threadState.isProfiling()) {
            invokeProfileFunction(virtualFrame, location, profileFun, threadState, event, arg);
            return true;
        }
        return false;
    }

    @InliningCutoff
    private void profilePendingCExceptions(VirtualFrame frame, BytecodeNode location) {
        getInstrumentationData(frame, location).profileCEventCallablesForException(this, frame, location);
    }

    private void clearPendingCExceptions(VirtualFrame frame, BytecodeNode location) {
        getInstrumentationData(frame, location).clearProfileCEventCallableStack();
    }

    @InliningCutoff
    private void invokeTraceFunction(VirtualFrame virtualFrame, BytecodeNode location, Object traceFun, PythonContext.PythonThreadState threadState,
                    PythonContext.TraceEvent event, Object arg, int line) {
        if (threadState.isTracing()) {
            return;
        }
        assert event != PythonContext.TraceEvent.DISABLED;
        threadState.tracingStart(event);
        PFrame pyFrame = ensurePyFrame(virtualFrame, location);
        /**
         * Call events use the thread-local trace function, which returns a "local" trace function
         * to use for other trace events.
         */
        boolean useLocalFn = event != TraceEvent.CALL;
        Object traceFn = useLocalFn ? pyFrame.getLocalTraceFun() : traceFun;
        if (traceFn == null) {
            threadState.tracingStop();
            return;
        }
        Object nonNullArg = arg == null ? PNone.NONE : arg;

        try {
            /**
             * The PFrame syncs to the line of the current bci. Sometimes this location is
             * inaccurate and needs to be overridden (e.g., when tracing an implicit return at the
             * end of a function, we need to trace the line of the last statement executed).
             */
            if (line != -1) {
                pyFrame.setLineLock(line);
            }

            Object result = getTracingNodes(location).tracingCallNode.execute(virtualFrame, traceFn, pyFrame, event.pythonName, nonNullArg);
            // https://github.com/python/cpython/issues/104232
            if (useLocalFn) {
                Object realResult = result == PNone.NONE ? traceFn : result;
                pyFrame.setLocalTraceFun(realResult);
            } else if (result != PNone.NONE) {
                pyFrame.setLocalTraceFun(result);
            } else {
                pyFrame.setLocalTraceFun(null);
            }
        } catch (Throwable e) {
            threadState.setTraceFun(null, null, getLanguage());
            throw e;
        } finally {
            if (line != -1) {
                pyFrame.lineUnlock();
            }
            threadState.tracingStop();
        }
    }

    @InliningCutoff
    private void traceOrProfileCall(VirtualFrame frame, BytecodeNode bytecode, int bci) {
        PythonThreadState threadState = getThreadState();
        Object traceFun = threadState.getTraceFun();
        if (traceFun != null) {
            int line = bciToLine(bci, bytecode);
            invokeTraceFunction(frame, bytecode, traceFun, threadState, TraceEvent.CALL, null, line);
        }
        Object profileFun = threadState.getProfileFun();
        if (profileFun != null) {
            invokeProfileFunction(frame, bytecode, profileFun, threadState, ProfileEvent.CALL, null);
        }
    }

    @InliningCutoff
    private void traceLine(VirtualFrame frame, BytecodeNode location, int line) {
        PythonThreadState threadState = getThreadState();
        InstrumentationData instrumentationData = getInstrumentationData(frame, location);

        // TODO: this should never happen by nature of how we emit TraceLine, but sometimes does.
        // needs investigation.
        if (line == instrumentationData.getPastLine()) {
            return;
        }
        instrumentationData.setPastLine(line);
        instrumentationData.setNonClearingPastLine(line);

        PFrame pyFrame = ensurePyFrame(frame, location);
        if (pyFrame.getTraceLine()) {
            Object traceFun = threadState.getTraceFun();
            if (traceFun != null) {
                invokeTraceFunction(frame, location, traceFun, threadState, TraceEvent.LINE, null, line);
            }
        }
    }

    @InliningCutoff
    private void traceLineAtLoopHeader(VirtualFrame frame, BytecodeNode location, int line) {
        PythonThreadState threadState = getThreadState();
        InstrumentationData instrumentationData = getInstrumentationData(frame, location);
        int pastLine = instrumentationData.getPastLine();

        instrumentationData.setPastLine(line);
        instrumentationData.setNonClearingPastLine(line);

        PFrame pyFrame = ensurePyFrame(frame, location);
        if (pyFrame.getTraceLine()) {
            /**
             * A loop should always be traced once, even if it is not entered. We also need to trace
             * the loop header on each iteration. To accomplish this, we emit a TraceLine at the top
             * of each loop (before loop initialization) and a TraceLineAtLoopHeader before the loop
             * condition evaluates. To avoid tracing twice on the first iteration, we need to check
             * our line against pastLine.
             */
            if (line != pastLine) {
                Object traceFun = threadState.getTraceFun();
                if (traceFun != null) {
                    invokeTraceFunction(frame, location, traceFun, threadState, TraceEvent.LINE, null, line);
                }
            }
            /**
             * If the loop is all on one line, we need to trace on each iteration (even though the
             * line hasn't changed). Clear pastLine so the line comparison above succeeds.
             */
            instrumentationData.clearPastLine();
        }
    }

    @InliningCutoff
    private void clearTraceLine(VirtualFrame frame, BytecodeNode location) {
        InstrumentationData instrumentationData = getInstrumentationData(frame, location);
        instrumentationData.clearPastLine();
    }

    @InliningCutoff
    private void traceOrProfileReturn(VirtualFrame frame, BytecodeNode location, Object value) {
        PythonThreadState threadState = getThreadState();
        Object traceFun = threadState.getTraceFun();
        if (traceFun != null) {
            InstrumentationData instrumentationData = getInstrumentationData(frame, location);
            int pastLine = instrumentationData.getNonClearingPastLine();
            invokeTraceFunction(frame, location, traceFun, threadState, TraceEvent.RETURN, value, pastLine);
        }
        Object profileFun = threadState.getProfileFun();
        if (profileFun != null) {
            invokeProfileFunction(frame, location, profileFun, threadState, ProfileEvent.RETURN, value);
        }
    }

    @InliningCutoff
    private PException traceException(VirtualFrame frame, BytecodeNode bytecode, int bci, PException pe) {
        PException result = pe;

        PythonThreadState threadState = getThreadState();
        profilePendingCExceptions(frame, bytecode);
        // We should only trace the exception if tracing is enabled.
        if (threadState.getTraceFun() != null && !pe.getShouldTrace()) {
            PFrame pyFrame = ensurePyFrame(frame, bytecode);
            // We use the local function for tracing exceptions.
            if (pyFrame.getLocalTraceFun() != null) {
                pe.markAsCaught(frame, this);
                Object peForPython = pe.getEscapedException();
                Object peType = GetClassNode.executeUncached(peForPython);
                Object traceback = ExceptionNodes.GetTracebackNode.executeUncached(peForPython);
                try {
                    invokeTraceFunction(frame, bytecode, null, threadState, TraceEvent.EXCEPTION,
                                    PFactory.createTuple(getLanguage(), new Object[]{peType, peForPython, traceback}),
                                    bciToLine(bci, bytecode));
                } catch (PException newPe) {
                    // If the trace function raises, handle its exception instead.
                    result = newPe;
                    // Below, we get the exception for reraise in order to hide the original
                    // raising site that's being traced (i.e., hiding the original cause).
                }
                // The exception was reified already. Return a new exception that looks like this
                // catch didn't happen.
                result = result.getExceptionForReraise(bytecode, !isInternal());
                result.setCatchLocation(bci, bytecode);
            }
        }
        return result;
    }

    @Instrumentation(storeBytecodeIndex = true)
    public static final class TraceOrProfileCall {
        @Specialization
        public static void perform(VirtualFrame frame,
                        @Bind Node location,
                        @Bind PBytecodeDSLRootNode root,
                        @Bind BytecodeNode bytecode,
                        @Bind("$bytecodeIndex") int bci) {
            root.traceOrProfileCall(frame, bytecode, bci);
        }
    }

    @Instrumentation(storeBytecodeIndex = true)
    @ConstantOperand(type = int.class)
    public static final class TraceLine {
        @Specialization
        public static void perform(VirtualFrame frame,
                        int line,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root) {
            root.traceLine(frame, location, line);
        }
    }

    @Instrumentation(storeBytecodeIndex = true)
    @ConstantOperand(type = int.class)
    public static final class TraceLineAtLoopHeader {
        @Specialization
        public static void perform(VirtualFrame frame,
                        int line,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root) {
            root.traceLineAtLoopHeader(frame, location, line);
        }
    }

    @Instrumentation(storeBytecodeIndex = false)
    public static final class ClearTraceLine {
        @Specialization
        public static void perform(VirtualFrame frame,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root) {
            root.clearTraceLine(frame, location);
        }
    }

    @Instrumentation(storeBytecodeIndex = false)
    public static final class InstrumentCallable {
        @Specialization
        public static Object perform(VirtualFrame frame, Object callable,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root) {
            PythonThreadState threadState = root.getThreadState();
            if (threadState.isProfiling()) {
                return callable;
            }
            InstrumentationData instrumentationData = root.getInstrumentationData(frame, location);
            if (threadState.getProfileFun() == null) {
                if (instrumentationData.hasProfileCEventCallables()) {
                    instrumentationData.pushProfileCEventCallable(null);
                }
                return callable;
            }
            Object profileArg = getBuiltinProfileArg(callable);
            if (profileArg != null) {
                instrumentationData.pushProfileCEventCallable(profileArg);
            } else if (instrumentationData.hasProfileCEventCallables()) {
                instrumentationData.pushProfileCEventCallable(null);
            }
            return callable;
        }
    }

    @Instrumentation(storeBytecodeIndex = true)
    public static final class InstrumentCall {
        @Specialization
        public static Object perform(VirtualFrame frame, Object value,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root) {
            PythonThreadState threadState = root.getThreadState();
            if (!threadState.isProfiling()) {
                root.getInstrumentationData(frame, location).startProfileCEventCall(root, frame, location);
            }
            return value;
        }
    }

    @Instrumentation(storeBytecodeIndex = true)
    public static final class InstrumentCallReturn {
        @Specialization
        public static Object perform(VirtualFrame frame, Object value,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root) {
            PythonThreadState threadState = root.getThreadState();
            if (threadState.isProfiling()) {
                return value;
            }
            InstrumentationData instrumentationData = root.getInstrumentationData(frame, location);
            if (threadState.getProfileFun() == null) {
                instrumentationData.exitProfileCall();
                return value;
            }
            Object profileArg = instrumentationData.exitProfileCall();
            if (profileArg != null) {
                root.profileCEvent(frame, location, profileArg, ProfileEvent.C_RETURN);
            }
            return value;
        }
    }

    @Instrumentation(storeBytecodeIndex = true)
    public static final class TraceOrProfileReturn {
        @Specialization
        public static Object perform(VirtualFrame frame, Object value,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root) {
            root.traceOrProfileReturn(frame, location, value);
            return value;
        }
    }

    @Instrumentation(storeBytecodeIndex = true)
    @ConstantOperand(type = int.class, specifyAtEnd = true)
    public static final class TraceLineWithArgument {
        @Specialization
        public static Object perform(VirtualFrame frame, Object value, int line,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root) {
            if (line != -1) {
                root.traceLine(frame, location, line);
            }
            return value;
        }
    }

    @Override
    public Throwable interceptInternalException(Throwable throwable, VirtualFrame frame, BytecodeNode bytecodeNode, int bci) {
        if (needsTraceAndProfileInstrumentation()) {
            clearPendingCExceptions(frame, bytecodeNode);
        }
        PythonLanguage language = getLanguage();
        if (language.getEngineOption(PythonOptions.CatchAllExceptions) && (throwable instanceof Exception || throwable instanceof AssertionError)) {
            return ExceptionUtils.wrapJavaException(throwable, this, PFactory.createBaseException(language, SystemError, ErrorMessages.M, new Object[]{throwable}));
        }
        PException wrapped = ExceptionUtils.wrapJavaExceptionIfApplicable(bytecodeNode, throwable);
        return wrapped != null ? wrapped : throwable;
    }

    @Override
    public AbstractTruffleException interceptTruffleException(AbstractTruffleException ex, VirtualFrame frame, BytecodeNode bytecodeNode, int bci) {
        if (ex instanceof PException pe) {
            pe.setCatchLocation(bci, bytecodeNode);

            if (needsTraceAndProfileInstrumentation() && !getThreadState().isTracing()) {
                pe = traceException(frame, bytecodeNode, bci, pe);
            }

            // Fill in the __context__, if available.
            if (getCaughtExceptionNode == null) {
                CompilerDirectives.transferToInterpreterAndInvalidate();
                getCaughtExceptionNode = insert(ExceptionStateNodes.GetCaughtExceptionNode.create());
            }
            AbstractTruffleException context = getCaughtExceptionNode.execute(frame);
            if (context instanceof PException pe2 && !pe.isReraised()) {
                if (chainExceptionsNode == null) {
                    CompilerDirectives.transferToInterpreterAndInvalidate();
                    chainExceptionsNode = insert(ChainExceptionsNode.create());
                }
                chainExceptionsNode.execute(pe, pe2);
            }
            return pe;
        }

        return ex;
    }

    @Override
    public boolean setsUpCalleeContext() {
        return true;
    }

    @Override
    public String getName() {
        if (co == null) {
            // getName can be called by validation code before the code unit has been set.
            return null;
        }
        return co.name.toJavaStringUncached();
    }

    @Override
    public String getQualifiedName() {
        if (co == null) {
            // getQualifiedName can be called by validation code before the code unit has been set.
            return null;
        }
        return co.qualname.toJavaStringUncached();
    }

    @Override
    public Signature getSignature() {
        return signature;
    }

    public BytecodeDSLCodeUnit getCodeUnit() {
        return co;
    }

    public int getFirstLineno() {
        return co.startLine;
    }

    @Override
    public abstract boolean isCaptureFramesForTrace(boolean compiledFrame);

    @TruffleBoundary
    public int bciToLine(int bci, BytecodeNode bytecodeNode) {
        SourceSection sourceSection = getSourceSectionForLocation(bci, bytecodeNode);
        if (sourceSection != null) {
            return sourceSection.getStartLine();
        }
        return -1;
    }

    @TruffleBoundary
    public SourceSection getSourceSectionForLocation(BytecodeLocation location) {
        SourceSection sourceSection = null;
        if (location != null) {
            sourceSection = location.getSourceLocation();
        }

        if (sourceSection == null) {
            /**
             * If we don't have a source section, fall back on the root node's source section. This
             * can happen, for example, when throwing into an unstarted generator, where we don't
             * have an actual location (and the first line of the root node is expected).
             */
            sourceSection = getSourceSection();
        }

        return sourceSection;
    }

    @TruffleBoundary
    public SourceSection getSourceSectionForLocation(int bci, BytecodeNode bytecodeNode) {
        BytecodeLocation location;
        try {
            location = bytecodeNode.getBytecodeLocation(bci).ensureSourceInformation();
        } catch (MarshalModuleBuiltins.ReparseError e) {
            throw PRaiseNode.raiseStatic(bytecodeNode, SystemError, ErrorMessages.FAILED_TO_REPARSE_BYTECODE_FILE);
        }
        return getSourceSectionForLocation(location);
    }

    public static int bciToLasti(int bci, BytecodeNode bytecodeNode) {
        if (bci <= 0) {
            return bci;
        }
        int number = 0;
        for (Instruction instruction : bytecodeNode.getInstructions()) {
            if (instruction.isInstrumentation()) {
                continue;
            }
            if (instruction.getBytecodeIndex() >= bci) {
                return number;
            }
            // Emulate CPython's fixed 2-word instructions.
            number += 2;
        }
        return -1;
    }

    public static int lastiToBci(int lasti, BytecodeNode bytecodeNode) {
        if (lasti < 0) {
            return 0;
        }
        Iterator<Instruction> iter = bytecodeNode.getInstructions().iterator();
        assert iter.hasNext();

        int nexti = 0;
        Instruction result;
        do {
            result = iter.next();
            if (result.isInstrumentation()) {
                continue;
            }
            nexti += 2;
        } while (nexti <= lasti && iter.hasNext());
        return result.getBytecodeIndex();
    }

    @Override
    protected byte[] extractCode(Node node) {
        return MarshalModuleBuiltins.serializeCodeUnit(node, getLanguage(), co);
    }

    private static Object checkUnboundCell(PCell cell, int index, BytecodeNode bytecodeNode) {
        Object result = cell.getRef();
        if (result == null) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            BytecodeDSLCodeUnit codeUnit = ((PBytecodeDSLRootNode) bytecodeNode.getRootNode()).getCodeUnit();
            if (index < codeUnit.cellvars.length) {
                TruffleString localName = codeUnit.cellvars[index];
                throw PRaiseNode.raiseStatic(bytecodeNode, PythonBuiltinClassType.UnboundLocalError, ErrorMessages.LOCAL_VAR_REFERENCED_BEFORE_ASSIGMENT, localName);
            } else {
                TruffleString localName = codeUnit.freevars[index - codeUnit.cellvars.length];
                throw PRaiseNode.raiseStatic(bytecodeNode, PythonBuiltinClassType.NameError, ErrorMessages.UNBOUNDFREEVAR, localName);
            }
        }
        return result;
    }

    public PCell readClassCell(BytecodeFrame frame) {
        if (classcellIndex < 0) {
            return null;
        }
        return (PCell) getLocalValueOrNull(frame, classcellIndex);
    }

    public PCell readClassCell(VirtualFrame frame, BytecodeNode bytecodeNode) {
        if (classcellIndex < 0) {
            return null;
        }
        return (PCell) getLocalValueOrNull(bytecodeNode, frame, classcellIndex);
    }

    public static Object getLocalValueOrNull(BytecodeNode bytecodeNode, Frame frame, int index) {
        Object result = bytecodeNode.getLocalValue(0, frame, index);
        if (result == BytecodeNode.INVALID) {
            return null;
        }
        return result;
    }

    public static Object getLocalValueOrNull(BytecodeFrame frame, int index) {
        Object result = frame.getLocalValue(index);
        if (result == BytecodeNode.INVALID) {
            return null;
        }
        return result;
    }

    public boolean hasSelf() {
        return selfIndex >= 0;
    }

    public Object readSelf(Frame frame, BytecodeNode bytecodeNode) {
        if (selfIndex < 0) {
            return null;
        } else if (selfIndex == 0) {
            return getLocalValueOrNull(bytecodeNode, frame, 0);
        } else {
            PCell selfCell = (PCell) bytecodeNode.getLocalValue(0, frame, selfIndex);
            return selfCell.getRef();
        }
    }

    public Object readSelf(BytecodeFrame frame) {
        if (selfIndex < 0) {
            return null;
        } else if (selfIndex == 0) {
            return getLocalValueOrNull(frame, 0);
        } else {
            PCell selfCell = (PCell) frame.getLocalValue(selfIndex);
            return selfCell.getRef();
        }
    }

    public Object readYieldFromGenerator(BytecodeNode bytecodeNode, MaterializedFrame frame) {
        return getLocalValueOrNull(bytecodeNode, frame, yieldFromGeneratorIndex);
    }

    public boolean hasYieldFromGenerator() {
        return yieldFromGeneratorIndex != -1;
    }

    public Assumption getFunctionCodeFinalAssumption() {
        CompilerAsserts.neverPartOfCompilation();
        Assumption assumption = functionCodeFinalAssumption.get();
        if (assumption == null) {
            assumption = Truffle.getRuntime().createAssumption("code stable assumption");
            if (!functionCodeFinalAssumption.compareAndSet(null, assumption)) {
                assumption = functionCodeFinalAssumption.get();
            }
        }
        return assumption;
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class ArrayIndex {
        @Specialization
        public static Object doObject(int i, Object[] array) {
            return array[i];
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class UnwrapException {
        @Specialization
        public static Object doPException(PException ex) {
            return ex.getEscapedException();
        }

        @Fallback
        public static Object doOther(Object ex) {
            // Let interop exceptions be
            assert ex instanceof AbstractTruffleException;
            return ex;
        }
    }

    /**
     * This yield is always the first instruction executed in a generator function after the usual
     * function prolog.
     * <p>
     * This allows us to have the same root node calling convention and type for generator functions
     * and for regular functions and don't make any distinction between them on the caller side.
     * <p>
     * Moreover, we can share the same root node for the generator function, and the generator
     * function body, which follows after this first "internal" yield. At this point when we are
     * creating the {@link PGenerator} object, we already have what will be the generator frame with
     * all the prolog executed (so arguments shuffled into the right locals, etc.). Note: Python
     * provides access to the generator frame even before the generator was started.
     */
    @Yield
    public static final class YieldGenerator {
        @Specialization
        public static Object doYield(
                        @Bind MaterializedFrame continuationFrame,
                        @Bind Node inliningTarget,
                        @Bind ContinuationRootNode continuationRootNode,
                        @Bind PBytecodeDSLRootNode innerRoot,
                        @Bind BytecodeNode bytecodeNode) {
            return createGenerator(continuationFrame, inliningTarget, continuationRootNode, innerRoot);
        }

        private static PythonAbstractObject createGenerator(MaterializedFrame continuationFrame, Node inliningTarget,
                        ContinuationRootNode continuationRootNode, PBytecodeDSLRootNode innerRoot) {
            Object[] arguments = continuationFrame.getArguments();
            PFunction generatorFunction = PArguments.getFunctionObject(arguments);
            assert generatorFunction != null;
            PythonLanguage language = PythonLanguage.get(inliningTarget);
            PArguments.setFrameInfo(continuationFrame, new PFrame.Reference(innerRoot, PFrame.Reference.EMPTY));
            if (innerRoot.getCodeUnit().isGenerator()) {
                return PFactory.createGenerator(language, generatorFunction, innerRoot, continuationRootNode, continuationFrame);
            } else if (innerRoot.getCodeUnit().isCoroutine()) {
                return PFactory.createCoroutine(language, generatorFunction, innerRoot, continuationRootNode, continuationFrame);
            } else if (innerRoot.getCodeUnit().isAsyncGenerator()) {
                return PFactory.createAsyncGenerator(language, generatorFunction, innerRoot, continuationRootNode, continuationFrame);
            }
            throw CompilerDirectives.shouldNotReachHere("Unknown generator/coroutine type");
        }
    }

    /**
     * Resumes execution after the artificial yield of the generator object
     * ({@link YieldGenerator}).
     */
    @Instrumentation(storeBytecodeIndex = true)
    public static final class ResumeYieldGenerator {
        @Specialization
        public static Object doObject(VirtualFrame frame, Object generator,
                        @Bind PBytecodeDSLRootNode root,
                        @Bind BytecodeNode bytecode,
                        @Bind("$bytecodeIndex") int bci) {
            root.resetInstrumentationDataForResume(frame, bytecode, bci);
            root.traceOrProfileCall(frame, bytecode, bci);
            return generator;
        }
    }

    @Instrumentation(storeBytecodeIndex = true)
    public static final class TraceYieldValue {
        @Specialization
        public static Object doObject(Object value,
                        @Bind MaterializedFrame frame,
                        @Bind PBytecodeDSLRootNode root,
                        @Bind BytecodeNode bytecode) {
            root.traceOrProfileReturn(frame, bytecode, value);
            return value;
        }
    }

    /**
     * Performs some clean-up steps before suspending execution, and updates the generator state.
     */
    @Yield
    public static final class YieldValue {
        @Specialization
        public static Object doObject(Object value,
                        @Bind ContinuationRootNode continuationRootNode,
                        @Bind MaterializedFrame frame,
                        @Bind PBytecodeDSLRootNode root,
                        @Bind BytecodeNode bytecode) {
            // Suspended generators have no backref
            PArguments.getFrameInfo(frame.getArguments()).setCallerInfo(PFrame.Reference.EMPTY);
            // we may need to synchronize the generator's frame locals to the PFrame if it escaped
            root.calleeContext.exit(frame, root, bytecode);
            return ContinuationResult.create(continuationRootNode, frame, value);
        }
    }

    /**
     * Some operations take a single Object[] operand (e.g., {@link MakeTuple}). To pass a
     * fixed-length sequence of elements to these operands (e.g., to instantiate a constant tuple)
     * we need to first collect the values into an Object[].
     */
    @Operation(storeBytecodeIndex = false)
    public static final class CollectToObjectArray {
        @Specialization
        public static Object[] perform(@Variadic Object[] values) {
            return values;
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class Contains {
        @Specialization
        static Object contains(VirtualFrame frame, Object item, Object container,
                        @Bind Node inliningTarget,
                        @Cached PySequenceContainsNode containsNode) {
            return containsNode.execute(frame, inliningTarget, container, item);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    public static final class WriteName {
        @Specialization
        public static void perform(VirtualFrame frame, TruffleString name, Object value,
                        @Cached WriteNameNode writeNode) {
            writeNode.execute(frame, name, value);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = TruffleString.class)
    @ImportStatic(PGuards.class)
    public static final class ReadName {
        static Object readFromLocalsFastPath(VirtualFrame frame, TruffleString attributeId, ReadAttributeFromPythonObjectNode readNode) {
            Object specialArgument = PArguments.getSpecialArgument(frame);
            if (specialArgument instanceof PDict dict && dict.getDictStorage() instanceof DynamicObjectStorage s) {
                return readNode.execute(s.getStore(), attributeId, PNone.NO_VALUE);
            }
            return PNone.NO_VALUE;
        }

        @ForceQuickening
        @Specialization(guards = "!isNoValue(result)", limit = "1")
        public static Object doLocalFastPath(VirtualFrame frame, TruffleString name,
                        @Cached(inline = false) ReadAttributeFromPythonObjectNode readAttrNode,
                        @Bind("readFromLocalsFastPath(frame, name, readAttrNode)") Object result) {
            return result;
        }

        @StoreBytecodeIndex
        @Specialization(replaces = "doLocalFastPath")
        public static Object doFull(VirtualFrame frame, TruffleString name,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetItemOrNull getLocal,
                        @Cached ReadGlobalOrBuiltinNode readGlobalOrBuiltinNode,
                        @Cached InlinedConditionProfile hasLocalsProfile) {
            Object locals = PArguments.getSpecialArgument(frame);
            Object result = null;
            if (hasLocalsProfile.profile(inliningTarget, locals != null)) {
                result = getLocal.execute(frame, inliningTarget, locals, name);
            }
            if (result == null) {
                return readGlobalOrBuiltinNode.execute(frame, name);
            }
            return result;
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    public static final class DeleteName {
        @Specialization(guards = "hasLocals(frame)")
        public static void performLocals(VirtualFrame frame, TruffleString name,
                        @Bind Node inliningTarget,
                        @Cached PyObjectDelItem deleteNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                deleteNode.execute(frame, inliningTarget, PArguments.getSpecialArgument(frame), name);
            } catch (PException e) {
                throw raiseNode.raiseNameError(inliningTarget, name);
            }
        }

        @Specialization(guards = "!hasLocals(frame)")
        public static void performGlobals(VirtualFrame frame, TruffleString name,
                        @Cached DeleteGlobalNode deleteNode) {
            deleteNode.executeWithGlobals(frame, PArguments.getGlobalsNoCast(frame), name);
        }

        public static boolean hasLocals(VirtualFrame frame) {
            return PArguments.getSpecialArgument(frame) != null;
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalRangeAccessor.class)
    public static final class CopyArguments {
        @Specialization
        @ExplodeLoop
        public static void perform(VirtualFrame frame, LocalRangeAccessor locals,
                        @Bind BytecodeNode bytecodeNode) {
            for (int i = 0; i < locals.getLength(); i++) {
                locals.setObject(bytecodeNode, frame, i, PArguments.getArgument(frame, i));
            }
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class ClearArguments {
        @Specialization
        @ExplodeLoop
        public static void perform(VirtualFrame frame, int count,
                        @Bind BytecodeNode bytecodeNode) {
            for (int i = 0; i < count; i++) {
                PArguments.setArgument(frame.getArguments(), i, null);
            }
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class LoadVariableArguments {
        @Specialization
        public static Object perform(VirtualFrame frame, int index,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createTuple(rootNode.getLanguage(), (Object[]) PArguments.getArgument(frame, index));
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class LoadKeywordArguments {
        @Specialization
        public static Object perform(VirtualFrame frame, int index,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createDict(rootNode.getLanguage(), (PKeyword[]) PArguments.getArgument(frame, index));
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = double.class)
    @ConstantOperand(type = double.class)
    public static final class LoadComplex {
        @Specialization
        public static Object perform(double real, double imag,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createComplex(rootNode.getLanguage(), real, imag);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = BigInteger.class)
    public static final class LoadBigInt {
        @Specialization
        public static Object perform(BigInteger bigInt,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createInt(rootNode.getLanguage(), bigInt);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = byte[].class, dimensions = 0)
    public static final class LoadBytes {
        @Specialization
        public static Object perform(byte[] bytes,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createBytes(rootNode.getLanguage(), bytes);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class GetIter {
        @Specialization
        public static Object perform(VirtualFrame frame, Object receiver,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetIter getIterNode) {
            return getIterNode.execute(frame, inliningTarget, receiver);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class FormatStr {
        @Specialization
        public static Object perform(VirtualFrame frame, Object object,
                        @Bind Node inliningTarget,
                        @Cached PyObjectStrAsObjectNode strNode) {
            return strNode.execute(frame, inliningTarget, object);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class FormatRepr {
        @Specialization
        public static Object perform(VirtualFrame frame, Object object,
                        @Bind Node inliningTarget,
                        @Cached PyObjectReprAsObjectNode reprNode) {
            return reprNode.execute(frame, inliningTarget, object);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class FormatAscii {
        @Specialization
        public static Object perform(VirtualFrame frame, Object object,
                        @Bind Node inliningTarget,
                        @Cached PyObjectAsciiAsObjectNode asciiNode) {
            return asciiNode.execute(frame, inliningTarget, object);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class PrintExpr {
        @Specialization
        public static void perform(VirtualFrame frame, Object object,
                        @Cached PrintExprNode printExprNode) {
            printExprNode.execute(frame, object);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class MatchKeys {
        @Specialization
        public static boolean perform(VirtualFrame frame, LocalAccessor values, Object map, Object[] keys,
                        @Bind BytecodeNode bytecodeNode,
                        @Cached MatchKeysNode node) {
            Object match = node.execute(frame, map, keys);
            values.setObject(bytecodeNode, frame, match);
            return match != PNone.NONE;
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class MatchClass {
        @Specialization
        public static Object perform(VirtualFrame frame, LocalAccessor attributes, Object subject, Object type, int nargs, TruffleString[] kwArgs, @Bind BytecodeNode bytecodeNode,
                        @Cached MatchClassNode node) {
            Object attrs = node.execute(frame, subject, type, nargs, kwArgs);
            if (attrs != null) {
                attributes.setObject(bytecodeNode, frame, attrs);
                return true;
            }
            return false;
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = TruffleString.class, name = "name")
    @ConstantOperand(type = TruffleString.class, name = "qualifiedName")
    @ConstantOperand(type = int.class)
    public static final class MakeFunction {
        @Specialization(guards = "isSingleContext(rootNode)", excludeForUncached = true)
        public static Object functionSingleContext(VirtualFrame frame,
                        TruffleString name,
                        TruffleString qualifiedName,
                        @SuppressWarnings("unused") int codeIndex,
                        Object[] defaults,
                        Object[] kwDefaultsObject,
                        Object closure,
                        Object annotations,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind("getCodeUnit(rootNode, codeIndex)") BytecodeDSLCodeUnit codeUnit,
                        @Cached("getCode(frame, codeIndex, codeUnit)") PCode code,
                        @Cached(value = "getCodeStableAssumption(code)", uncached = "getCodeStableAssumption(code)") Assumption codeStableAssumption,
                        @Shared @Cached DynamicObject.PutNode putNode) {
            return createFunction(frame, name, qualifiedName, codeUnit.getDocstring(),
                            code, defaults, kwDefaultsObject, closure, annotations, codeStableAssumption, rootNode, putNode);
        }

        @Specialization(replaces = "functionSingleContext")
        public static Object functionMultiContext(VirtualFrame frame,
                        TruffleString name,
                        TruffleString qualifiedName,
                        @SuppressWarnings("unused") int codeIndex,
                        Object[] defaults,
                        Object[] kwDefaultsObject,
                        Object closure,
                        Object annotations,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind("getCodeUnit(rootNode, codeIndex)") BytecodeDSLCodeUnit codeUnit,
                        @Bind("getCode(frame, codeIndex, codeUnit)") PCode code,
                        @Cached(value = "getCodeStableAssumption(code)", uncached = "getCodeStableAssumption(code)") Assumption codeStableAssumption,
                        @Shared @Cached DynamicObject.PutNode putNode) {
            return createFunction(frame, name, qualifiedName, codeUnit.getDocstring(),
                            code, defaults, kwDefaultsObject, closure, annotations, codeStableAssumption, rootNode, putNode);
        }

        @Idempotent
        protected static boolean isSingleContext(Node node) {
            return PythonLanguage.get(node).isSingleContext();
        }

        @NeverDefault
        static Assumption getCodeStableAssumption(PCode code) {
            PBytecodeDSLRootNode rootNode = code.getRootNode();
            return rootNode.getFunctionCodeFinalAssumption();
        }

        @NeverDefault
        protected static PCode getCode(VirtualFrame frame, int codeIndex, BytecodeDSLCodeUnit codeUnit) {
            PCode thisCode = PArguments.getCodeObject(frame);
            return thisCode.getOrCreateChildCode(codeIndex, codeUnit);
        }

        protected static BytecodeDSLCodeUnit getCodeUnit(PBytecodeDSLRootNode rootNode, int codeIndex) {
            return (BytecodeDSLCodeUnit) rootNode.getCodeUnit().constants[codeIndex];
        }

        protected static PFunction createFunction(VirtualFrame frame,
                        TruffleString name, TruffleString qualifiedName, TruffleString doc,
                        PCode code, Object[] defaults,
                        Object[] kwDefaultsObject, Object closure, Object annotations,
                        Assumption codeStableAssumption, PBytecodeDSLRootNode node,
                        DynamicObject.PutNode putNode) {
            PKeyword[] kwDefaults = new PKeyword[kwDefaultsObject.length];
            // Note: kwDefaultsObject should be a result of operation MakeKeywords, which produces
            // PKeyword[]
            PythonUtils.arraycopy(kwDefaultsObject, 0, kwDefaults, 0, kwDefaults.length);
            PFunction function = PFactory.createFunction(PythonLanguage.get(node), name, qualifiedName, code, PArguments.getGlobals(frame), defaults, kwDefaults, (PCell[]) closure,
                            codeStableAssumption);

            if (annotations != null) {
                putNode.execute(function, T___ANNOTATIONS__, annotations);
            }
            if (doc != null) {
                putNode.execute(function, T___DOC__, doc);
            }

            return function;
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class Pow {
        @Specialization
        public static Object doIt(VirtualFrame frame, Object left, Object right,
                        @Cached PyNumberPowerNode powNode) {
            return powNode.execute(frame, left, right);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class InPlacePow {
        @Specialization
        public static Object doIt(VirtualFrame frame, Object left, Object right,
                        @Cached PyNumberInPlacePowerNode ipowNode) {
            return ipowNode.execute(frame, left, right);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class ForIterate {

        @Specialization
        public static boolean doIntegerSequence(VirtualFrame frame, LocalAccessor output, PIntegerSequenceIterator iterator,
                        @Bind BytecodeNode bytecode) {
            return doInteger(frame, output, iterator, bytecode);
        }

        @Specialization
        public static boolean doIntRange(VirtualFrame frame, LocalAccessor output, PIntRangeIterator iterator,
                        @Bind BytecodeNode bytecode) {
            return doInteger(frame, output, iterator, bytecode);
        }

        private static boolean doInteger(VirtualFrame frame, LocalAccessor output,
                        PIntegerIterator iterator, BytecodeNode bytecode) {
            if (!iterator.hasNext()) {
                iterator.setExhausted();
                return false;
            }
            output.setInt(bytecode, frame, iterator.next());
            return true;
        }

        @Specialization
        public static boolean doObjectIterator(VirtualFrame frame, LocalAccessor output, PObjectSequenceIterator iterator,
                        @Bind BytecodeNode bytecode) {
            if (!iterator.hasNext()) {
                iterator.setExhausted();
                return false;
            }
            Object value = iterator.next();
            output.setObject(bytecode, frame, value);
            return value != null;
        }

        @Specialization
        public static boolean doLongIterator(VirtualFrame frame, LocalAccessor output, PLongSequenceIterator iterator,
                        @Bind BytecodeNode bytecode) {
            if (!iterator.hasNext()) {
                iterator.setExhausted();
                return false;
            }
            output.setLong(bytecode, frame, iterator.next());
            return true;
        }

        @Specialization
        public static boolean doLongRange(VirtualFrame frame, LocalAccessor output, PLongRangeIterator iterator,
                        @Bind BytecodeNode bytecode) {
            if (!iterator.hasNext()) {
                iterator.setExhausted();
                return false;
            }
            output.setLong(bytecode, frame, iterator.nextLong());
            return true;
        }

        @Specialization
        public static boolean doDoubleIterator(VirtualFrame frame, LocalAccessor output, PDoubleSequenceIterator iterator,
                        @Bind BytecodeNode bytecode) {
            if (!iterator.hasNext()) {
                iterator.setExhausted();
                return false;
            }
            output.setDouble(bytecode, frame, iterator.next());
            return true;
        }

        @Specialization
        @StoreBytecodeIndex
        @InliningCutoff
        public static boolean doIterator(VirtualFrame frame, LocalAccessor output, Object object,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached PyIterNextNode next,
                        @Cached IsBuiltinObjectProfile errorProfile) {
            try {
                Object value = next.execute(frame, inliningTarget, object);
                output.setObject(bytecode, frame, value);
                return true;
            } catch (IteratorExhausted e) {
                return false;
            }
        }
    }

    /**
     * Specialized instruction for {@code super(T, o)} calls where T and o may be null, which means
     * the arguments were not provided. This operation either produces the super object, or returns
     * placeholder {@link #BUILTIN_SUPER} that indicates that the following operation
     * SuperGetAttribute can take the fast-path.
     * <p>
     * TODO: when Bytecode DSL supports multi-value return operations, we can return the super
     * object/placeholder and {@code actualType} and {@code actualObject} directly instead of taking
     * LocalAccessors.
     */
    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    @ImportStatic(PythonBuiltinClassType.class)
    public static final class SuperCall {
        static final Object BUILTIN_SUPER = new Object();

        @ForceQuickening
        @Specialization(guards = "isBuiltinSuperProfile.profileClass(inliningTarget, callable, Super)", //
                        limit = "1", rewriteOn = FastPathBailoutException.class, excludeForUncached = false)
        public static Object check(VirtualFrame frame,
                        LocalAccessor actualType, LocalAccessor actualObject, Object callable, Object explicitType, Object explicitObject,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root,
                        @Cached IsBuiltinClassExactProfile isBuiltinSuperProfile,
                        @Cached CellBuiltins.GetRefNode getRefNode,
                        @Cached TypeNodes.IsTypeNode isTypeNode,
                        @Cached GetClassNode getClassNode,
                        @Cached IsSubtypeNode isSubtypeNode,
                        @Cached IsForeignObjectNode isForeignObjectNode) throws FastPathBailoutException {
            Object type = explicitType;
            Object object = explicitObject;
            if (type == null) {
                PCell classCell = root.readClassCell(frame, location);
                type = classCell == null ? null : getRefNode.execute(inliningTarget, classCell);
                object = root.readSelf(frame, location);
            }
            /*
             * Leave proxy __class__ lookup and error creation to the ordinary super constructor.
             * Checking a native operand can initialize its type. We deliberately allow Python code
             * run during that initialization to observe a stale BCI to avoid a store here.
             */
            if (type == null || object == null || object instanceof PNone || isForeignObjectNode.execute(inliningTarget, object) || !isTypeNode.execute(inliningTarget, type)) {
                throw FastPathBailoutException.INSTANCE;
            }
            if (!isTypeNode.execute(inliningTarget, object) || !isSubtypeNode.execute(object, type)) {
                Object objectType = getClassNode.execute(inliningTarget, object);
                if (!isSubtypeNode.execute(objectType, type)) {
                    throw FastPathBailoutException.INSTANCE;
                }
            }
            actualType.setObject(location, frame, type);
            actualObject.setObject(location, frame, object);
            return BUILTIN_SUPER;
        }

        @InliningCutoff
        @StoreBytecodeIndex
        @Specialization(replaces = "check")
        public static Object doSuper(VirtualFrame frame,
                        LocalAccessor actualType, LocalAccessor actualObject, Object callable, Object explicitType, Object explicitObject,
                        @Bind BytecodeNode location,
                        @Cached CallNode callNode) {
            // SuperGetAttribute still consumes both locals on the generic path.
            actualType.setObject(location, frame, PNone.NO_VALUE);
            actualObject.setObject(location, frame, PNone.NO_VALUE);
            if (explicitType == null) {
                return callNode.execute(frame, callable);
            }
            return callNode.execute(frame, callable, explicitType, explicitObject);
        }

    }

    /**
     * Specialized instruction for super attribute accesses of form {@code super(T, o).foo}. The
     * first argument is either the {@link SuperCall#BUILTIN_SUPER} placeholder or the actual super
     * object. If the first argument is the placeholder, then the following two arguments are the
     * {@code T} and {@code o} from the {@code super} call that wasn't actually performed - this
     * indicates that we can take a fast-path for what would be a builtin super object.
     */
    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    @ConstantOperand(type = boolean.class)
    @ConstantOperand(type = LocalAccessor.class)
    @ImportStatic(SuperCall.class)
    public static final class SuperGetAttribute {
        @ForceQuickening
        @Specialization(guards = "superObject == BUILTIN_SUPER")
        public static Object doFastPath(VirtualFrame frame,
                        TruffleString key, boolean method, @SuppressWarnings("unused") LocalAccessor receiver,
                        Object superObject, Object type, Object object,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode location,
                        @Bind PBytecodeDSLRootNode root,
                        @Cached TypeNodes.IsTypeNode isTypeNode,
                        @Cached GetClassNode getClassNode,
                        @Cached IsSubtypeNode isSubtypeNode,
                        @Cached LookupAttributeInMRONode.Super lookupNode,
                        @Cached GetObjectSlotsNode getSlotsNode,
                        @Cached CallSlotDescrGet callGetSlotNode,
                        @Cached InlinedConditionProfile hasDescrGetProfile,
                        @Cached InlinedConditionProfile classBindingProfile,
                        @Cached CallSlotGetAttrNode getAttrNode) {
            assert !shouldInternConstant(key) || isInterned(key);
            Object objectType;
            if (isTypeNode.execute(inliningTarget, object) && isSubtypeNode.execute(object, type)) {
                objectType = object;
            } else {
                objectType = getClassNode.execute(inliningTarget, object);
            }
            Object result = lookupNode.execute(frame, type, objectType, key);
            if (result == PNone.NO_VALUE || result == LookupAttributeInMRONode.Super.NO_MRO_SUFFIX) {
                /*
                 * Search only attributes of the proxy itself. Re-entering super.__getattribute__
                 * would repeat an MRO lookup, including arbitrary dictionary-key equality.
                 */
                SuperObject proxy = PFactory.createSuperObject(PythonLanguage.get(root));
                proxy.init(type, objectType, object);
                result = getAttrNode.execute(frame, inliningTarget, ObjectBuiltins.SLOTS, proxy, key);
                return method ? new BoundDescriptor(result) : result;
            }
            boolean classBinding = classBindingProfile.profile(inliningTarget, object == objectType);
            if (method && !classBinding && MaybeBindDescriptorNode.isMethodDescriptor(result)) {
                return result;
            }
            TpSlots slots = getSlotsNode.execute(inliningTarget, result);
            if (hasDescrGetProfile.profile(inliningTarget, slots.tp_descr_get() != null)) {
                Object instance = classBinding ? PNone.NO_VALUE : object;
                result = callGetSlotNode.execute(frame, inliningTarget, slots.tp_descr_get(), result, instance, objectType);
            }
            return method ? new BoundDescriptor(result) : result;
        }

        @ForceQuickening
        @Specialization(replaces = "doFastPath")
        public static Object doGeneric(VirtualFrame frame,
                        TruffleString key, boolean method, LocalAccessor receiver,
                        Object superObject, @SuppressWarnings("unused") Object type, @SuppressWarnings("unused") Object object,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode location,
                        @Cached PyObjectGetAttr getAttributeNode) {
            assert !shouldInternConstant(key) || isInterned(key);
            Object result = getAttributeNode.execute(frame, inliningTarget, superObject, key);
            if (method) {
                receiver.setObject(location, frame, superObject);
                return new BoundDescriptor(result);
            }
            return result;
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = TruffleString.class)
    @ImportStatic({PythonUtils.class, PGuards.class, GetAttribute.class})
    public static final class GetMethod {
        /**
         * NO_VALUE result indicates that we should bail out to the full lookup
         */
        @NeverDefault
        static Object findStringMethod(Node n, TruffleString name) {
            Object descr = LookupAttributeInMRONode.findAttr(PythonContext.get(n), PythonBuiltinClassType.PString, name, ReadAttributeFromPythonObjectNode.getUncached());
            // NO_VALUE would mean we need to lookup on the instance, non-method descriptor means that it's going to be something non-callable.
            // This is certainly going to lead to some error, so not interesting for fast-path
            return MaybeBindDescriptorNode.isMethodDescriptor(descr) ? descr : PNone.NO_VALUE;
        }

        // Strings are by far the most common builtin objects on which we look up methods
        @ForceQuickening
        @Specialization(guards = "!isNoValue(result)", excludeForUncached = false)
        public static Object doStringFastPath(VirtualFrame frame, TruffleString name, TruffleString obj,
                        @Cached(value = "findStringMethod($node, name)", allowUncached = true, weak = true) Object result) {
            assert !shouldInternConstant(name) || isInterned(name);
            return result;
        }

        @ForceQuickening
        @Specialization(guards = {
                        /* static checks: */ "!hasMaterializedDict(cachedShape)", "!isBuiltin(cachedShape)", "noInstanceAttribute", "!isNoValue(result)", //
                        /* dynamic checks: */ "obj.getShape() == cachedShape"}, //
                        assumptions = "typeStableAssumption", //
                        limit = "2", excludeForUncached = true)
        public static Object doFastPath(VirtualFrame frame, TruffleString name, PythonObject obj,
                        @Cached("obj.getShape()") Shape cachedShape,
                        @Cached("cachedShape.getProperty(name) == null") boolean noInstanceAttribute,
                        @Cached(value = "loadCacheableAttr(obj, cachedShape, name)", weak = true) Object result,
                        @Cached("getTypeStableAssumption(cachedShape)") Assumption typeStableAssumption) {
            assert !shouldInternConstant(name) || isInterned(name);
            assert typeStableAssumption != null;
            assert PythonLanguage.get(null).isSingleContext(); // implied by type stable assumption being single ctx only
            assert obj.checkDictFlags();
            return result;
        }

        public static Assumption getTypeStableAssumption(Shape cachedShape) {
            Object type = cachedShape.getDynamicType();
            if (type instanceof PythonBuiltinClassType || type instanceof PythonBuiltinClass) {
                return null; // meaning: nothing to check
            } else if (type instanceof PythonClass pythonClass) {
                return pythonClass.getTypeStableAssumption();
            }
            // earlier guards should have ensured this
            throw CompilerDirectives.shouldNotReachHere();
        }

        @Idempotent
        public static boolean isBuiltin(Shape cachedShape) {
            return cachedShape.getDynamicType() instanceof PythonBuiltinClassType ||
                            cachedShape.getDynamicType() instanceof PythonBuiltinClass;
        }

        @ForceQuickening
        @Specialization(guards = {
                        /* static checks: */ "!hasMaterializedDict(cachedShape)", "isBuiltin(cachedShape)", "noInstanceAttribute", "!isNoValue(result)", //
                        /* dynamic checks: */ "obj.getShape() == cachedShape"}, //
                        limit = "2", excludeForUncached = true)
        public static Object doFastPathBuiltin(VirtualFrame frame, TruffleString name, PythonObject obj,
                        @Cached("obj.getShape()") Shape cachedShape,
                        @Cached("cachedShape.getProperty(name) == null") boolean noInstanceAttribute,
                        @Cached(value = "loadCacheableAttr(obj, cachedShape, name)", weak = true) Object result) {
            assert !shouldInternConstant(name) || isInterned(name);
            assert obj.checkDictFlags();
            return result;
        }

        @ForceQuickening
        @Specialization(guards = {
                        /* static checks: */ "!canBeSpecial", "!hasMaterializedDict(cachedShape)", "isBuiltinModule(cachedShape)", "getter != null", //
                        /* dynamic checks: */ "getter.accepts(obj)"}, //
                        rewriteOn = FastPathBailoutException.class, //
                        limit = "2", excludeForUncached = true)
        public static Object doModuleFastPath(VirtualFrame frame, TruffleString name, PythonModule obj,
                        @Cached("obj.getShape()") Shape cachedShape,
                        @Cached("canBeSpecialMethod(name)") boolean canBeSpecial,
                        @Cached("getPropertyGetterWithFinalAssumption(cachedShape, name)") PropertyGetter getter) throws FastPathBailoutException {
            assert !shouldInternConstant(name) || isInterned(name);
            return new BoundDescriptor(GetAttribute.getValue(getter, obj));
        }

        public static Object loadCacheableAttr(PythonObject object, Shape cachedShape, TruffleString key) {
            assert object.checkDictFlags();
            Object klass = cachedShape.getDynamicType();
            TpSlots klassSlots = null;
            if (klass instanceof PythonBuiltinClassType type) {
                klassSlots = type.getSlots();
            } else if (klass instanceof PythonClass pyClass) {
                klassSlots = pyClass.getTpSlots();
            }
            if (klassSlots == null || !GetAttribute.hasObjectOrModuleGetattro(klassSlots)) {
                return PNone.NO_VALUE;
            }

            // guard should have already checked that the shape doesn't have that key
            assert DynamicObject.GetNode.getUncached().execute(object, key, null) == null;

            Object descr;
            if (klass instanceof PythonBuiltinClassType type) {
                descr = LookupAttributeInMRONode.findAttr(type, key);
            } else {
                descr = LookupAttributeInMRONode.lookupSlowPathNoSideEffects(klass, key);
            }

            if (MaybeBindDescriptorNode.isMethodDescriptor(descr)) {
                return descr;
            }
            return PNone.NO_VALUE;
        }

        static PDecoratedMethod getStaticMethod(Shape shape, TruffleString name) {
            Object value = GetAttribute.getUnshadowedTypeAttribute(shape, name);
            return value instanceof PDecoratedMethod method && GetClassNode.executeUncached(method) == PythonBuiltinClassType.PStaticmethod ? method : null;
        }

        @ForceQuickening
        @Specialization(guards = {"method != null",
                        "obj.getShape() == cachedShape"}, assumptions = "typeStableAssumption", rewriteOn = FastPathBailoutException.class, limit = "3", excludeForUncached = true)
        static Object doStaticMethod(TruffleString name, PythonObject obj,
                        @Cached("obj.getShape()") Shape cachedShape,
                        @Cached(value = "getStaticMethod(cachedShape, name)", weak = true) PDecoratedMethod method,
                        @Cached("getShapeTypeStableAssumption(cachedShape)") Assumption typeStableAssumption) throws FastPathBailoutException {
            assert !shouldInternConstant(name) || isInterned(name);
            assert obj.checkDictFlags();
            Object callable = method.getCallable();
            if (callable == null) {
                throw FastPathBailoutException.INSTANCE;
            }
            return new BoundDescriptor(callable);
        }

        @Specialization(replaces = {"doStringFastPath", "doFastPath", "doFastPathBuiltin", "doModuleFastPath", "doStaticMethod"})
        @ForceQuickening
        @StoreBytecodeIndex
        public static Object doIt(VirtualFrame frame,
                        TruffleString name, Object obj,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetMethod getMethod) {
            assert !shouldInternConstant(name) || isInterned(name);
            return getMethod.execute(frame, inliningTarget, obj, name);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = TruffleString.class)
    @ImportStatic({PGuards.class, TpSlots.class, PythonUtils.class, DynamicObjectStorage.class, GetClassNode.class})
    public static final class GetAttribute {
        @Idempotent
        public static boolean isBuiltinModule(Shape cachedShape) {
            return cachedShape.getDynamicType() == PythonBuiltinClassType.PythonModule;
        }

        @Idempotent
        public static boolean canBeSpecialMethod(TruffleString key) {
            CompilerAsserts.neverPartOfCompilation();
            return TpSlots.canBeSpecialMethod(key, CodePointLengthNode.getUncached(), CodePointAtIndexUTF32Node.getUncached());
        }

        public static Object getValue(PropertyGetter getter, PythonObject obj) throws FastPathBailoutException {
            assert obj.checkDictFlags();
            Object value = getter.get(obj);
            if (value == PNone.NO_VALUE) {
                throw FastPathBailoutException.INSTANCE;
            }
            return value;
        }

        public static int getIntValue(PropertyGetter getter, PythonObject obj) throws FastPathBailoutException, UnexpectedResultException {
            assert obj.checkDictFlags();
            try {
                return getter.getInt(obj);
            } catch (UnexpectedResultException e) {
                if (e.getResult() == PNone.NO_VALUE) {
                    throw FastPathBailoutException.INSTANCE;
                }
                throw e;
            }
        }

        // Explicitly cache the constant key: Truffle DSL currently treats constant operands as dynamic
        // when deciding whether guards can be evaluated only during specialization activation.
        @Specialization(guards = {
                        "!canBeSpecialMethod(cachedKey)", //
                        "getter != null", //
                        "!hasMaterializedDict(getShape(getter))", "isBuiltinModule(getShape(getter))", //
                        "getter.accepts(receiver)"}, //
                        rewriteOn = {FastPathBailoutException.class, UnexpectedResultException.class}, limit = "3")
        static int doModuleInt(TruffleString key, PythonModule receiver,
                        @Cached("key") TruffleString cachedKey,
                        @Cached("getPropertyGetterWithFinalAssumption(receiver.getShape(), key)") PropertyGetter getter) throws FastPathBailoutException, UnexpectedResultException {
            assert !shouldInternConstant(key) || isInterned(key);
            assert key == cachedKey;
            return getIntValue(getter, receiver);
        }

        @ForceQuickening
        @Specialization(guards = {
                        "!canBeSpecialMethod(cachedKey)", //
                        "getter != null", //
                        "!hasMaterializedDict(getShape(getter))", "isBuiltinModule(getShape(getter))", //
                        "getter.accepts(receiver)"}, //
                        replaces = "doModuleInt", rewriteOn = FastPathBailoutException.class, limit = "3")
        static Object doModule(TruffleString key, PythonModule receiver,
                        @Cached("key") TruffleString cachedKey,
                        @Cached("getPropertyGetterWithFinalAssumption(receiver.getShape(), key)") PropertyGetter getter) throws FastPathBailoutException {
            assert !shouldInternConstant(key) || isInterned(key);
            assert key == cachedKey;
            return getValue(getter, receiver);
        }

        static Object loadCacheableTypeAttr(PythonManagedClass object, TruffleString key) {
            return loadCacheableTypeAttr(object, key, false);
        }

        // Mutable value classes are accepted only by the specialization that checks their identity and stability.
        static Object loadCacheableTypeAttr(PythonManagedClass object, TruffleString key, boolean allowMutableValueClass) {
            assert object.checkDictFlags();
            // Dunder attributes may be descriptors on the metaclass, which take precedence over the type dictionary.
            if (canBeSpecialMethod(key)) {
                return PNone.NO_VALUE;
            }
            Object value = LookupAttributeInMRONode.lookupSlowPathNoSideEffects(object, key);
            if (value == null || value == PNone.NO_VALUE) {
                return PNone.NO_VALUE;
            }
            // Some types with known tp_descr_get implementation that just return itself when
            // `instance` parameter to tp_descr_get is NO_VALUE
            if (value instanceof PBuiltinFunction || value instanceof PFunction) {
                assert !PythonOptions.detailedAssertionsEnabled() || CallSlotDescrGet.executeUncached(GetObjectSlotsNode.executeUncached(value).tp_descr_get(), value, PNone.NO_VALUE, object) == value;
                return value;
            }
            if (PGuards.isForeignObject(value)) {
                return PNone.NO_VALUE;
            }
            Object valueKlass = GetClassNode.executeUncached(value);
            if (isImmutableNonDescriptor(valueKlass)) {
                return value;
            }
            if (allowMutableValueClass && isMutableNonDescriptor(valueKlass)) {
                return value;
            }
            return PNone.NO_VALUE;
        }

        static boolean isImmutableNonDescriptor(Object klass) {
            // An exact module can change its class even though its builtin type is immutable.
            return klass instanceof PythonBuiltinClassType type &&
                            type != PythonBuiltinClassType.PythonModule && type.getSlots().tp_descr_get() == null;
        }

        static boolean isMutableNonDescriptor(Object klass) {
            return klass == PythonBuiltinClassType.PythonModule ||
                            klass instanceof PythonClass pyClass && pyClass.getTpSlots().tp_descr_get() == null;
        }

        @Idempotent
        public static boolean isSingleContext() {
            CompilerAsserts.neverPartOfCompilation();
            return PythonLanguage.get(null).isSingleContext();
        }

        @Idempotent
        public static boolean isBuiltinTypeType(Shape cachedShape) {
            return cachedShape.getDynamicType() == PythonBuiltinClassType.PythonClass;
        }

        static PythonManagedClass getManagedClassOrNull(Object receiver) {
            return receiver instanceof PythonManagedClass klass ? klass : null;
        }

        public static Assumption getTypeStableAssumptionForReceiver(PythonManagedClass klass) {
            return klass instanceof PythonClass pc ? pc.getTypeStableAssumption() : null;
        }

        @Idempotent
        public static boolean canCacheBuiltinTypeMultiContext(Object value, PythonManagedClass receiver) {
            CompilerAsserts.neverPartOfCompilation();
            return !isSingleContext() && receiver instanceof PythonBuiltinClass && PythonLanguage.canCache(value);
        }

        @Specialization(guards = {
                        "isSingleContext()", "cachedReceiver != null", "!isNoValue(result)", //
                        "!hasMaterializedDict(cachedShape)", "isBuiltinTypeType(cachedShape)", //
                        /* dynamic checks: */ "isSameObject(receiver, cachedReceiver)"}, //
                        rewriteOn = {UnexpectedResultException.class, InvalidAssumptionException.class}, limit = "3")
        static int doTypeInt(@SuppressWarnings("unused") VirtualFrame frame, TruffleString key, Object receiver,
                        @Bind Node inliningTarget,
                        @Cached(value = "getManagedClassOrNull(receiver)", weak = true) PythonManagedClass cachedReceiver,
                        @Cached("cachedReceiver.getShape()") Shape cachedShape,
                        @Cached("loadCacheableTypeAttr(cachedReceiver, key)") Object result,
                        @Cached("getTypeStableAssumptionForReceiver(cachedReceiver)") Assumption typeStableAssumption) throws UnexpectedResultException, InvalidAssumptionException {
            assert !shouldInternConstant(key) || isInterned(key);
            checkAssumption(typeStableAssumption);
            if (result instanceof Integer) {
                return (int) result;
            }
            throw new UnexpectedResultException(result);
        }

        @ForceQuickening
        @Specialization(guards = {
                        "isSingleContext()", "cachedReceiver != null", "!isNoValue(result)", //
                        "!hasMaterializedDict(cachedShape)", "isBuiltinTypeType(cachedShape)", //
                        /* dynamic checks: */ "isSameObject(receiver, cachedReceiver)"}, //
                        rewriteOn = InvalidAssumptionException.class, replaces = "doTypeInt", limit = "3")
        static Object doType(@SuppressWarnings("unused") VirtualFrame frame, TruffleString key, Object receiver,
                        @Bind Node inliningTarget,
                        @Cached(value = "getManagedClassOrNull(receiver)", weak = true) PythonManagedClass cachedReceiver,
                        @Cached("cachedReceiver.getShape()") Shape cachedShape,
                        @Cached("loadCacheableTypeAttr(cachedReceiver, key)") Object result,
                        @Cached("getTypeStableAssumptionForReceiver(cachedReceiver)") Assumption typeStableAssumption) throws InvalidAssumptionException {
            assert !shouldInternConstant(key) || isInterned(key);
            checkAssumption(typeStableAssumption);
            return result;
        }

        @ForceQuickening
        @Specialization(guards = {
                        "cachedReceiver != null", "canCacheBuiltinTypeMultiContext(result, cachedReceiver)", "!isNoValue(result)", //
                        "!hasMaterializedDict(cachedShape)", "isBuiltinTypeType(cachedShape)", //
                        /* dynamic checks: */ "isSameObject(receiver, cachedReceiver)"}, //
                        limit = "3", excludeForUncached = true)
        static Object doBuiltinTypeMultiContext(@SuppressWarnings("unused") VirtualFrame frame, TruffleString key, Object receiver,
                        @Bind Node inliningTarget,
                        @Cached(value = "getManagedClassOrNull(receiver)", weak = true) PythonManagedClass cachedReceiver,
                        @Cached("cachedReceiver.getShape()") Shape cachedShape,
                        @Cached("loadCacheableTypeAttr(cachedReceiver, key)") Object result) {
            assert !shouldInternConstant(key) || isInterned(key);
            return result;
        }

        static Object getValueClass(Object value) {
            return GetClassNode.executeUncached(value);
        }

        @NonIdempotent
        static boolean isSameValueClass(Object currentValueClass, Object cachedValueClass) {
            return currentValueClass == cachedValueClass;
        }

        static Assumption getValueTypeStableAssumption(Object klass) {
            return klass instanceof PythonClass pyClass ? pyClass.getTypeStableAssumption() : null;
        }

        @ForceQuickening
        @Specialization(guards = {
                        "isSingleContext()", "cachedReceiver != null", "!isNoValue(result)", //
                        "!hasMaterializedDict(cachedShape)", "isBuiltinTypeType(cachedShape)", //
                        /* dynamic checks: */ "isSameObject(receiver, cachedReceiver)", "isSameValueClass(currentValueClass, valueClass)"}, //
                        limit = "3", excludeForUncached = true, rewriteOn = InvalidAssumptionException.class)
        static Object doTypeMutableNonDescriptor(@SuppressWarnings("unused") VirtualFrame frame, TruffleString key, Object receiver,
                        @Bind Node inliningTarget,
                        @Cached(value = "getManagedClassOrNull(receiver)", weak = true) PythonManagedClass cachedReceiver,
                        @Cached("cachedReceiver.getShape()") Shape cachedShape,
                        @Cached("loadCacheableTypeAttr(cachedReceiver, key, true)") Object result,
                        @Cached(value = "getValueClass(result)", weak = true) Object valueClass,
                        @Cached("getValueTypeStableAssumption(valueClass)") Assumption valueTypeStableAssumption,
                        @Cached("getTypeStableAssumptionForReceiver(cachedReceiver)") Assumption typeStableAssumption,
                        @SuppressWarnings("unused") @Cached GetClassNode getClassNode,
                        @Bind("getClassNode.execute(inliningTarget, result)") Object currentValueClass) throws InvalidAssumptionException {
            assert !shouldInternConstant(key) || isInterned(key);
            checkAssumption(typeStableAssumption);
            checkAssumption(valueTypeStableAssumption);
            return result;
        }

        private static boolean hasObjectOrModuleGetattro(TpSlots slots) {
            return slots.tp_getattro() == ObjectBuiltins.SLOTS.tp_getattro() || slots.tp_getattro() == ModuleBuiltins.SLOTS.tp_getattro();
        }

        public static boolean canBypassDescriptorLookup(Shape cachedShape, TruffleString key) {
            assert PythonContext.get(null).ownsGil(); // otherwise re-check cachedMroLookupVersion, cachedShape
            CompilerAsserts.neverPartOfCompilation();
            Object type = cachedShape.getDynamicType();
            if (type instanceof PythonBuiltinClass pbc) {
                type = pbc.getType();
            }
            if (type instanceof PythonBuiltinClassType pbct) {
                // builtins cannot change
                return hasObjectOrModuleGetattro(pbct.getSlots()) && LookupAttributeInMRONode.findAttr(pbct, key) == PNone.NO_VALUE;
            } else if (type instanceof PythonClass klass) {
                return hasObjectOrModuleGetattro(klass.getTpSlots()) && LookupAttributeInMRONode.lookupSlowPathNoSideEffects(klass, key) == PNone.NO_VALUE;
            }
            return false;
        }

        public static Assumption getTypeStableAssumption(PythonClass klass) {
            return klass == null ? Assumption.ALWAYS_VALID : klass.getTypeStableAssumption();
        }

        public static Assumption getTypeStableAssumption(Shape cachedShape) {
            Object type = cachedShape.getDynamicType();
            if (type instanceof PythonBuiltinClassType || type instanceof PythonBuiltinClass) {
                return null;
            } else if (type instanceof PythonClass pythonClass) {
                return pythonClass.getTypeStableAssumption();
            }
            // Earlier guards ensure a Python class or an immutable builtin class.
            throw CompilerDirectives.shouldNotReachHere();
        }

        static Object getTypeAttribute(Shape shape, TruffleString key) {
            return getTypeGetAttro(shape) != null ? lookupTypeAttribute(shape, key) : null;
        }

        private static Object lookupTypeAttribute(Shape shape, TruffleString key) {
            Object type = shape.getDynamicType();
            if (type instanceof PythonBuiltinClass builtinClass) {
                type = builtinClass.getType();
            }
            if (type instanceof PythonBuiltinClassType builtinType) {
                return LookupAttributeInMRONode.findAttr(builtinType, key);
            }
            return LookupAttributeInMRONode.lookupSlowPathNoSideEffects(type, key);
        }

        static PProperty getProperty(Shape cachedShape, TruffleString key) {
            Object value = getTypeAttribute(cachedShape, key);
            // Property subclasses can override __get__, so only bypass exact builtin properties.
            return value instanceof PProperty property && GetClassNode.executeUncached(property) == PythonBuiltinClassType.PProperty ? property : null;
        }

        @ForceQuickening
        @StoreBytecodeIndex
        @Specialization(guards = {
                        /* static checks: */ "property != null", //
                        /* dynamic checks: */ "receiver.getShape() == cachedShape"}, //
                        rewriteOn = {FastPathBailoutException.class, InvalidAssumptionException.class}, //
                        limit = "3", excludeForUncached = true)
        static Object doProperty(VirtualFrame frame, TruffleString key, PythonObject receiver,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getProperty(cachedShape, key)") PProperty property,
                        @Cached("getTypeStableAssumption(cachedShape)") Assumption typeStableAssumption,
                        @Exclusive @Cached CallUnaryMethodNode callNode) throws FastPathBailoutException, InvalidAssumptionException {
            assert !shouldInternConstant(key) || isInterned(key);
            checkAssumption(typeStableAssumption);
            Object fget = property.getFget();
            if (fget == null) {
                throw FastPathBailoutException.INSTANCE;
            }
            return callNode.executeObject(frame, fget, receiver);
        }

        static IndexedSlotDescriptor getIndexedSlotDescriptor(Shape cachedShape, TruffleString key) {
            Object value = getTypeAttribute(cachedShape, key);
            return value instanceof IndexedSlotDescriptor descriptor ? descriptor : null;
        }

        @Idempotent
        static boolean isValidDescriptor(Shape cachedShape, IndexedSlotDescriptor descriptor) {
            CompilerAsserts.neverPartOfCompilation();
            assert cachedShape.getDynamicType() != null;
            return IsSubtypeNode.getUncached().execute(cachedShape.getDynamicType(), descriptor.getType());
        }

        static Object getIndexedSlotValue(Node inliningTarget, InlinedBranchProfile initProfile, PythonObject receiver, int index, int slotsCount) throws FastPathBailoutException {
            Object[] slots = GetOrCreateIndexedSlots.executeKnownCount(inliningTarget, initProfile, receiver, slotsCount);
            Object value = slots[index];
            if (value != null) {
                return value;
            }
            throw FastPathBailoutException.INSTANCE;
        }

        static int getIndexedSlotsCount(Shape cachedShape) {
            CompilerAsserts.neverPartOfCompilation();
            Object klass = cachedShape.getDynamicType();
            if (klass instanceof PythonBuiltinClassType type) {
                return PythonContext.get(null).lookupType(type).getIndexedSlotCount();
            } else if (klass instanceof PythonManagedClass pyClass) {
                return pyClass.getIndexedSlotCount();
            }
            throw CompilerDirectives.shouldNotReachHere();
        }

        @Specialization(guards = {
                        "indexedSlotDescriptor != null", "isValidDescriptor(cachedShape, indexedSlotDescriptor)", //
                        "receiver.getShape() == cachedShape"}, //
                        rewriteOn = {FastPathBailoutException.class, UnexpectedResultException.class, InvalidAssumptionException.class}, //
                        limit = "3", excludeForUncached = true)
        static int doIndexedSlotDescriptorInt(TruffleString key, PythonObject receiver,
                        @Bind Node inliningTarget,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getIndexedSlotDescriptor(cachedShape, key)") IndexedSlotDescriptor indexedSlotDescriptor,
                        @Cached("indexedSlotDescriptor.getIndex()") int index,
                        @Cached("getTypeStableAssumption(cachedShape)") Assumption typeStableAssumption,
                        @Cached("getIndexedSlotsCount(cachedShape)") int slotsCount,
                        @Exclusive @Cached InlinedBranchProfile initProfile) throws FastPathBailoutException, UnexpectedResultException, InvalidAssumptionException {
            assert !shouldInternConstant(key) || isInterned(key);
            checkAssumption(typeStableAssumption);
            Object value = getIndexedSlotValue(inliningTarget, initProfile, receiver, index, slotsCount);
            if (value instanceof Integer integer) {
                return integer;
            }
            throw new UnexpectedResultException(value);
        }

        @ForceQuickening
        @Specialization(guards = {
                        "indexedSlotDescriptor != null", "isValidDescriptor(cachedShape, indexedSlotDescriptor)", //
                        "receiver.getShape() == cachedShape"}, //
                        replaces = "doIndexedSlotDescriptorInt", //
                        rewriteOn = {FastPathBailoutException.class, InvalidAssumptionException.class}, limit = "3", excludeForUncached = true)
        static Object doIndexedSlotDescriptor(TruffleString key, PythonObject receiver,
                        @Bind Node inliningTarget,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getIndexedSlotDescriptor(cachedShape, key)") IndexedSlotDescriptor indexedSlotDescriptor,
                        @Cached("indexedSlotDescriptor.getIndex()") int index,
                        @Cached("getTypeStableAssumption(cachedShape)") Assumption typeStableAssumption,
                        @Cached("getIndexedSlotsCount(cachedShape)") int slotsCount,
                        @Exclusive @Cached InlinedBranchProfile initProfile) throws FastPathBailoutException, InvalidAssumptionException {
            assert !shouldInternConstant(key) || isInterned(key);
            checkAssumption(typeStableAssumption);
            return getIndexedSlotValue(inliningTarget, initProfile, receiver, index, slotsCount);
        }

        @Specialization(guards = {
                        /* static checks: */ "noDescriptor", "getter != null", "!hasMaterializedDict(getShape(getter))", //
                        /* dynamic checks: */ "getter.accepts(receiver)"}, //
                        assumptions = "typeStableAssumption", //
                        rewriteOn = {FastPathBailoutException.class, UnexpectedResultException.class}, limit = "5", excludeForUncached = true)
        static int doInstanceValueInt(TruffleString key, PythonObject receiver,
                        @Bind Node inliningTarget,
                        @Cached("canBypassDescriptorLookup(receiver.getShape(), key)") boolean noDescriptor,
                        @Cached("getPythonClassOrNull(receiver.getShape())") PythonClass cachedPythonClass,
                        @Cached("getTypeStableAssumption(cachedPythonClass)") Assumption typeStableAssumption,
                        @Cached("getPropertyGetterWithFinalAssumption(receiver.getShape(), key)") PropertyGetter getter) throws FastPathBailoutException, UnexpectedResultException {
            assert !shouldInternConstant(key) || isInterned(key);
            assert cachedPythonClass == null || PythonLanguage.get(null).isSingleContext();
            return getIntValue(getter, receiver);
        }

        @ForceQuickening
        @Specialization(guards = {
                        /* static checks: */ "noDescriptor", "getter != null", "!hasMaterializedDict(getShape(getter))", //
                        /* dynamic checks: */ "getter.accepts(receiver)"}, //
                        assumptions = "typeStableAssumption", //
                        replaces = "doInstanceValueInt", rewriteOn = FastPathBailoutException.class, limit = "5", excludeForUncached = true)
        static Object doInstanceValue(TruffleString key, PythonObject receiver,
                        @Bind Node inliningTarget,
                        @Cached("canBypassDescriptorLookup(receiver.getShape(), key)") boolean noDescriptor,
                        @Cached("getPythonClassOrNull(receiver.getShape())") PythonClass cachedPythonClass,
                        @Cached("getTypeStableAssumption(cachedPythonClass)") Assumption typeStableAssumption,
                        @Cached("getPropertyGetterWithFinalAssumption(receiver.getShape(), key)") PropertyGetter getter) throws FastPathBailoutException {
            assert !shouldInternConstant(key) || isInterned(key);
            assert cachedPythonClass == null || PythonLanguage.get(null).isSingleContext();
            return getValue(getter, receiver);
        }

        static TpSlot getTypeGetAttro(Shape shape) {
            Object type = shape.getDynamicType();
            TpSlots slots;
            if (type instanceof PythonBuiltinClassType builtinType) {
                slots = builtinType.getSlots();
            } else if (type instanceof PythonBuiltinClass builtinClass) {
                slots = builtinClass.getType().getSlots();
            } else if (type instanceof PythonClass pythonClass) {
                slots = pythonClass.getTpSlots();
            } else {
                return null;
            }
            TpSlot slot = slots.combined_tp_getattro_getattr();
            return slot == ObjectBuiltins.SLOTS.tp_getattro() || slot == ModuleBuiltins.SLOTS.tp_getattro() ? slot : null;
        }

        static Object getCacheableDescriptorAttribute(Shape shape, TruffleString key) {
            // Builtin shapes can be shared across contexts, but the descriptors are context-owned.
            if (!isSingleContext() || getTypeGetAttro(shape) == null) {
                return null;
            }
            return lookupTypeAttribute(shape, key);
        }

        static GetSetDescriptor getGetSetDescriptor(Shape shape, TruffleString key) {
            Object value = getCacheableDescriptorAttribute(shape, key);
            return value instanceof GetSetDescriptor descriptor && GetClassNode.executeUncached(descriptor) == PythonBuiltinClassType.GetSetDescriptor ? descriptor : null;
        }

        @Idempotent
        static boolean isValidGetSetDescriptor(Shape shape, GetSetDescriptor descriptor) {
            CompilerAsserts.neverPartOfCompilation();
            return IsSubtypeNode.getUncached().execute(shape.getDynamicType(), descriptor.getType());
        }

        @ForceQuickening
        @StoreBytecodeIndex
        @Specialization(guards = {
                        "descriptor != null", "isValidGetSetDescriptor(cachedShape, descriptor)", "getter != null", //
                        "receiver.getShape() == cachedShape"}, //
                        rewriteOn = InvalidAssumptionException.class, limit = "3", excludeForUncached = true)
        static Object doGetSetDescriptor(VirtualFrame frame, TruffleString key, PythonObject receiver,
                        @Bind Node inliningTarget,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getGetSetDescriptor(cachedShape, key)") GetSetDescriptor descriptor,
                        @Cached("descriptor.getGet()") Object getter,
                        @Cached("getTypeStableAssumption(cachedShape)") Assumption typeStableAssumption,
                        @Cached("getTypeGetAttro(cachedShape)") TpSlot cachedSlot,
                        @Exclusive @Cached CallUnaryMethodNode callNode,
                        @Exclusive @Cached ModuleBuiltins.LazyHandleGetattrExceptionNode handleException) throws InvalidAssumptionException {
            assert !shouldInternConstant(key) || isInterned(key);
            checkAssumption(typeStableAssumption);
            try {
                // The static subtype guard proves the descriptor's owner check.
                return callNode.executeObject(frame, getter, receiver);
            } catch (PException e) {
                if (cachedSlot == ModuleBuiltins.SLOTS.tp_getattro()) {
                    return handleModuleDescriptorException(frame, inliningTarget, (PythonModule) receiver, key, e, handleException);
                }
                throw e;
            }
        }

        @InliningCutoff
        private static Object handleModuleDescriptorException(VirtualFrame frame, Node inliningTarget, PythonModule receiver, TruffleString key, PException exception,
                        ModuleBuiltins.LazyHandleGetattrExceptionNode handleException) {
            return handleException.get(inliningTarget).execute(frame, receiver, key, exception);
        }

        static PTupleGetter getTupleGetter(Shape shape, TruffleString key) {
            if (getTypeGetAttro(shape) != ObjectBuiltins.SLOTS.tp_getattro()) {
                return null;
            }
            Object value = getCacheableDescriptorAttribute(shape, key);
            return value instanceof PTupleGetter getter && GetClassNode.executeUncached(getter) == PythonBuiltinClassType.PTupleGetter ? getter : null;
        }

        @ForceQuickening
        @Specialization(guards = {"getter != null", "receiver.getShape() == cachedShape"}, //
                        rewriteOn = InvalidAssumptionException.class, limit = "3", excludeForUncached = true)
        static Object doTupleGetter(TruffleString key, PTuple receiver,
                        @Bind Node inliningTarget,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getTupleGetter(cachedShape, key)") PTupleGetter getter,
                        @Cached("getter.getIndex()") int index,
                        @Cached("getTypeStableAssumption(cachedShape)") Assumption typeStableAssumption,
                        @Cached SequenceStorageSqItemNode sqItemNode) throws InvalidAssumptionException {
            assert !shouldInternConstant(key) || isInterned(key);
            checkAssumption(typeStableAssumption);
            return sqItemNode.execute(inliningTarget, receiver.getSequenceStorage(), index, ErrorMessages.TUPLE_OUT_OF_BOUNDS);
        }

        static Object getUnshadowedTypeAttribute(Shape shape, TruffleString key) {
            // A materialized dictionary can shadow the class attribute without changing the shape.
            if (PGuards.hasMaterializedDict(shape) || shape.getProperty(key) != null) {
                return null;
            }
            return getCacheableDescriptorAttribute(shape, key);
        }

        static Object getClassValue(Shape shape, TruffleString key) {
            Object value = getUnshadowedTypeAttribute(shape, key);
            return PythonLanguage.canCache(value) && value != PNone.NO_VALUE && isImmutableNonDescriptor(GetClassNode.executeUncached(value)) ? value : null;
        }

        @Specialization(guards = {"value != null",
                        "receiver.getShape() == cachedShape"}, assumptions = "typeStableAssumption", rewriteOn = UnexpectedResultException.class, limit = "5", excludeForUncached = true)
        static int doClassValueInt(TruffleString key, PythonObject receiver,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getClassValue(cachedShape, key)") Object value,
                        @Cached("getShapeTypeStableAssumption(cachedShape)") Assumption typeStableAssumption) throws UnexpectedResultException {
            assert !shouldInternConstant(key) || isInterned(key);
            assert receiver.checkDictFlags();
            if (value instanceof Integer integer) {
                return integer;
            }
            throw new UnexpectedResultException(value);
        }

        @ForceQuickening
        @Specialization(guards = {"value != null", "receiver.getShape() == cachedShape"}, assumptions = "typeStableAssumption", replaces = "doClassValueInt", limit = "5", excludeForUncached = true)
        static Object doClassValue(TruffleString key, PythonObject receiver,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getClassValue(cachedShape, key)") Object value,
                        @Cached("getShapeTypeStableAssumption(cachedShape)") Assumption typeStableAssumption) {
            assert !shouldInternConstant(key) || isInterned(key);
            assert receiver.checkDictFlags();
            return value;
        }

        static Assumption getShapeTypeStableAssumption(Shape shape) {
            return getTypeStableAssumption(GetClassNode.getPythonClassOrNull(shape));
        }

        static Object getCachedObjectOrModuleAttribute(Shape shape, TruffleString key) {
            if (getTypeGetAttro(shape) == null) {
                return null;
            }
            Object descr = lookupTypeAttribute(shape, key);
            // Builtin instance shapes can be shared across contexts, but their descriptors cannot.
            // Any non-PythonObject objects are not Python descriptors anyway
            if (descr == PNone.NO_VALUE || (isSingleContext() && descr instanceof PythonObject)) {
                return descr;
            }
            return null;
        }

        static boolean isObjectGetAttribute(Shape shape) {
            return getTypeGetAttro(shape) == ObjectBuiltins.SLOTS.tp_getattro();
        }

        /**
         * One last catch-(almost)-all specialization, before we rewrite to the really generic one.
         * <p/>
         * Keep the general object/module algorithm cached after a narrower quickening fails, or when an attribute is
         * a descriptor that has no dedicated quickening. The shape implies the receiver type; its stable assumption
         * also protects the cached MRO lookup. This specialization pulls up and shares inline caches that we would
         * have otherwise in GetClassNode/GetTpSlotsNode/LookupAttributeInMRONode.
         */
        @ForceQuickening
        @StoreBytecodeIndex
        @Specialization(guards = {"descr != null", "!hasMaterializedDict(cachedShape)", "receiver.getShape() == cachedShape"}, //
                        replaces = {"doModule", "doInstanceValue", "doType", "doTypeMutableNonDescriptor", "doProperty",
                                        "doIndexedSlotDescriptor", "doGetSetDescriptor", "doTupleGetter", "doClassValue"}, //
                        rewriteOn = {InvalidAssumptionException.class, FastPathBailoutException.class}, limit = "5", excludeForUncached = true)
        static Object doCachedObjectOrModule(VirtualFrame frame, TruffleString key, PythonObject receiver,
                        @Bind Node inliningTarget,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getCachedObjectOrModuleAttribute(cachedShape, key)") Object descr,
                        @Cached("getTypeStableAssumption(cachedShape)") Assumption typeStableAssumption,
                        @Cached("isObjectGetAttribute(cachedShape)") boolean isObjectSlot,
                        @Cached("getPropertyGetterWithFinalAssumption(cachedShape, key)") PropertyGetter getter,
                        @Cached GetPythonObjectSlotsNode getDescrSlotsNode,
                        @Cached CallSlotDescrGet.Lazy callDescrGet,
                        @Exclusive @Cached PRaiseNode raiseNode,
                        @Exclusive @Cached InlinedConditionProfile hasValueProfile,
                        @Exclusive @Cached ModuleBuiltins.LazyHandleGetattrExceptionNode handleException) throws InvalidAssumptionException, FastPathBailoutException {
            assert !shouldInternConstant(key) || isInterned(key);
            assert receiver.checkDictFlags();
            checkAssumption(typeStableAssumption);
            try {
                TpSlot get = null;
                boolean readInstance = true;
                // Note: descr is either PNone.NO_VALUE or PythonObject instance
                boolean hasDescr = descr != PNone.NO_VALUE;
                if (hasDescr) {
                    TpSlots descrSlots = getDescrSlotsNode.execute(inliningTarget, (PythonObject) descr);
                    if (descrSlots != null) {
                        get = descrSlots.tp_descr_get();
                        readInstance = get == null || !TpSlotDescrSet.PyDescr_IsData(descrSlots);
                    }
                }
                if (readInstance && getter != null) {
                    Object value = getter.get(receiver);
                    if (hasValueProfile.profile(inliningTarget, value != PNone.NO_VALUE)) {
                        return value;
                    }
                }
                if (hasDescr) {
                    if (get != null) {
                        // the cast to PythonObject is intentionally narrowing the type
                        return callDescrGet.get(inliningTarget).executeCached(frame, get, (PythonObject) descr, receiver, cachedShape.getDynamicType());
                    }
                    return descr;
                }
                throw raiseNode.raiseAttributeError(inliningTarget, ErrorMessages.OBJ_P_HAS_NO_ATTR_S, receiver, key);
            } catch (PException e) {
                if (isObjectSlot) {
                    throw e;
                }
                return handleCachedModuleException(frame, inliningTarget, (PythonModule) receiver, key, e, handleException);
            }
        }

        @InliningCutoff
        private static Object handleCachedModuleException(VirtualFrame frame, Node inliningTarget, PythonModule receiver, TruffleString key, PException exception,
                        ModuleBuiltins.LazyHandleGetattrExceptionNode handleException) {
            return handleException.get(inliningTarget).execute(frame, receiver, key, exception);
        }

        @ForceQuickening
        @Specialization(excludeForUncached = true, replaces = "doCachedObjectOrModule")
        @StoreBytecodeIndex
        public static Object doIt(VirtualFrame frame,
                        TruffleString key,
                        Object obj,
                        @Cached("create(key)") GetFixedAttributeNode getAttributeNode) {
            assert !shouldInternConstant(key) || isInterned(key);
            return getAttributeNode.execute(frame, obj);
        }

        @Specialization(replaces = "doIt")
        @InliningCutoff
        @StoreBytecodeIndex
        public static Object doItUncached(VirtualFrame frame, TruffleString key, Object obj,
                        @Bind Node inliningTargetForDummy,
                        @Cached PyObjectGetAttr dummyToForceStoreBCI) {
            assert !shouldInternConstant(key) || isInterned(key);
            return PyObjectGetAttr.getUncached().execute(frame, null, obj, key);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = TruffleString.class)
    @ImportStatic({PGuards.class, GetAttribute.class, GetClassNode.class})
    public static final class SetAttribute {
        private static boolean hasObjectSetattro(TpSlots slots) {
            return slots.tp_setattro() == ObjectBuiltins.SLOTS.tp_setattro();
        }

        public static boolean canBypassDescriptorLookupForStore(Shape cachedShape, TruffleString key) {
            Object descriptor = lookupWithDefaultSetattro(cachedShape, key);
            return descriptor != null && (descriptor == PNone.NO_VALUE || isBuiltinNonDataDescr(descriptor));
        }

        static IndexedSlotDescriptor getIndexedSlotDescriptorForStore(Shape cachedShape, TruffleString key) {
            Object descriptor = lookupWithDefaultSetattro(cachedShape, key);
            return descriptor instanceof IndexedSlotDescriptor indexedSlotDescriptor ? indexedSlotDescriptor : null;
        }

        private static Object lookupWithDefaultSetattro(Shape cachedShape, TruffleString key) {
            assert PythonContext.get(null).ownsGil(); // otherwise: re-check cachedShape, cachedMroLookupVersion
            CompilerAsserts.neverPartOfCompilation();
            Object type = cachedShape.getDynamicType();
            if (type instanceof PythonBuiltinClass pbc) {
                type = pbc.getType();
            }
            if (type instanceof PythonBuiltinClassType pbct && hasObjectSetattro(pbct.getSlots())) {
                return LookupAttributeInMRONode.findAttr(pbct, key);
            } else if (type instanceof PythonClass klass && hasObjectSetattro(klass.getTpSlots())) {
                return LookupAttributeInMRONode.lookupSlowPathNoSideEffects(klass, key);
            }
            return null;
        }

        private static boolean isBuiltinNonDataDescr(Object descr) {
            // This handles the situation where instance attribute is shadowed by a descriptor
            // that's not writeable (e.g., instance attribute and a method of the same name). This is only
            // valid, because we invalidate the type-stable assumption on any write and not just write of a new
            // attribute and the `descr` has builtin type, whose slots cannot be modified to gain tp_descr_set
            if (PGuards.isForeignObject(descr)) {
                return false;
            }
            Object descrClass = GetClassNode.executeUncached(descr);
            return descrClass instanceof PythonBuiltinClassType descrType && descrType.getSlots().tp_descr_set() == null;
        }

        @Idempotent
        public static boolean hasNoSlotsOrMaterializedDict(Shape cachedShape) {
            return (cachedShape.getFlags() & (PythonObject.HAS_DICT | PythonObject.HAS_SLOTS_BUT_NO_DICT_FLAG)) == 0;
        }

        @ForceQuickening
        @Specialization(guards = {
                        /* static checks: */ "noDescriptor", "hasNoSlotsOrMaterializedDict(cachedShape)", //
                        /* dynamic checks: */ "receiver.getShape() == cachedShape"}, //
                        assumptions = "typeStableAssumption", //
                        limit = "3")
        static void doInstanceValue(TruffleString key, Object value, PythonObject receiver,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("canBypassDescriptorLookupForStore(cachedShape, key)") boolean noDescriptor,
                        @Cached("getPythonClassOrNull(cachedShape)") PythonClass cachedPythonClass,
                        @Cached("getTypeStableAssumption(cachedPythonClass)") Assumption typeStableAssumption,
                        @Cached DynamicObject.PutNode putNode) {
            assert !shouldInternConstant(key) || isInterned(key);
            putNode.execute(receiver, key, value);
        }

        @ForceQuickening
        @Specialization(guards = {
                        "indexedSlotDescriptor != null", "isValidDescriptor(cachedShape, indexedSlotDescriptor)", //
                        "receiver.getShape() == cachedShape"}, //
                        assumptions = "typeStableAssumption", limit = "3", excludeForUncached = true)
        static void doIndexedSlotDescriptor(TruffleString key, Object value, PythonObject receiver,
                        @Bind Node inliningTarget,
                        @Cached("receiver.getShape()") Shape cachedShape,
                        @Cached("getIndexedSlotDescriptorForStore(cachedShape, key)") IndexedSlotDescriptor indexedSlotDescriptor,
                        @Cached("indexedSlotDescriptor.getIndex()") int index,
                        @Cached("getTypeStableAssumption(getPythonClassOrNull(cachedShape))") Assumption typeStableAssumption,
                        @Cached("getIndexedSlotsCount(cachedShape)") int slotsCount,
                        @Exclusive @Cached InlinedBranchProfile initProfile) {
            assert !shouldInternConstant(key) || isInterned(key);
            GetOrCreateIndexedSlots.executeKnownCount(inliningTarget, initProfile, receiver, slotsCount)[index] = value;
        }

        @StoreBytecodeIndex
        @Specialization(replaces = {"doInstanceValue", "doIndexedSlotDescriptor"})
        public static void doIt(VirtualFrame frame,
                        TruffleString key,
                        Object value,
                        Object object,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached PyObjectSetAttr setAttrNode) {
            assert !shouldInternConstant(key) || isInterned(key);
            setAttrNode.execute(frame, inliningTarget, object, key, value);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    public static final class DeleteAttribute {
        @Specialization
        @InliningCutoff
        public static void doObject(VirtualFrame frame,
                        TruffleString key,
                        Object object,
                        @Bind Node inliningTarget,
                        @Cached PyObjectSetAttrO setAttrO) {
            assert !shouldInternConstant(key) || isInterned(key);
            setAttrO.execute(frame, inliningTarget, object, key, PNone.NO_VALUE);

        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class DeleteItem {
        @Specialization
        public static void doWithFrame(VirtualFrame frame, Object primary, Object index,
                        @Bind Node inliningTarget,
                        @Cached PyObjectDelItem delItemNode) {
            delItemNode.execute(frame, inliningTarget, primary, index);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    public static final class WriteGlobal {
        @Specialization
        public static void perform(VirtualFrame frame, TruffleString name, Object value,
                        @Cached WriteGlobalNode writeNode) {
            writeNode.executeObject(frame, name, value);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    public static final class DeleteGlobal {
        @Specialization
        public static void perform(VirtualFrame frame, TruffleString name,
                        @Cached DeleteGlobalNode deleteNode) {
            deleteNode.executeWithGlobals(frame, PArguments.getGlobalsNoCast(frame), name);
        }
    }

    /**
     * Returns the {@code __build_class__} builtin.
     */
    @Operation(storeBytecodeIndex = true)
    public static final class LoadBuildClass {

        public static final TruffleString NAME = BuiltinNames.T___BUILD_CLASS__;

        @Specialization
        @InliningCutoff
        public static Object perform(VirtualFrame frame,
                        @Cached ReadBuiltinNode readNode) {
            return readNode.execute(frame, NAME);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class MakeList {
        @Specialization
        public static PList perform(@Variadic Object[] elements,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Cached SequenceFromArrayNode.ListFromArrayNode listFromArrayNode) {
            return listFromArrayNode.execute(rootNode.getLanguage(), elements);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ImportStatic({PBytecodeDSLRootNode.class})
    public static final class MakeSet {
        @Specialization(guards = "elements.length == 0")
        public static PSet doEmpty(VirtualFrame frame, @Variadic Object[] elements,
                        @Bind PBytecodeDSLRootNode rootNode) {
            // creates set backed by empty HashingStorage
            return PFactory.createSet(rootNode.getLanguage());
        }

        @Specialization(guards = "elements.length != 0")
        @StoreBytecodeIndex
        public static PSet doNonEmpty(VirtualFrame frame, @Variadic Object[] elements,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind Node inliningTarget,
                        @Cached MakeSetStorageNode makeSetStorageNode) {
            return PFactory.createSet(rootNode.getLanguage(), makeSetStorageNode.execute(frame, inliningTarget, elements));
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class MakeFrozenSet {
        @Specialization(guards = "elements.length == 0")
        public static PFrozenSet doEmpty(VirtualFrame frame, @Variadic Object[] elements,
                        @Bind PBytecodeDSLRootNode rootNode) {
            // creates set backed by empty HashingStorage
            return PFactory.createFrozenSet(rootNode.getLanguage());
        }

        @Specialization(guards = "elements.length != 0")
        @StoreBytecodeIndex
        public static PFrozenSet doNonEmpty(VirtualFrame frame, @Variadic Object[] elements,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind Node inliningTarget,
                        @Cached MakeSetStorageNode makeSetStorageNode) {
            return PFactory.createFrozenSet(rootNode.getLanguage(), makeSetStorageNode.execute(frame, inliningTarget, elements));
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class MakeTuple {
        @Specialization
        public static Object perform(@Variadic Object[] elements,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Cached SequenceFromArrayNode.TupleFromArrayNode tupleFromArrayNode) {
            return tupleFromArrayNode.execute(rootNode.getLanguage(), elements);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int[].class, dimensions = 0)
    public static final class MakeConstantIntList {
        @Specialization
        public static PList perform(int[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            PythonLanguage language = rootNode.getLanguage();
            if (!language.useNativePrimitiveStorage()) {
                return PFactory.createList(language, new IntSequenceStorage(PythonUtils.arrayCopyOf(array, array.length)));
            } else {
                return createNativeList(array, rootNode, language);
            }
        }

        @InliningCutoff
        private static PList createNativeList(int[] array, PBytecodeDSLRootNode rootNode, PythonLanguage language) {
            SequenceStorage storage = PythonContext.get(rootNode).nativeBufferContext.toNativeIntStorage(array);
            return PFactory.createList(language, storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = long[].class, dimensions = 0)
    public static final class MakeConstantLongList {
        @Specialization
        public static PList perform(long[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage = new LongSequenceStorage(PythonUtils.arrayCopyOf(array, array.length));
            return PFactory.createList(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = boolean[].class, dimensions = 0)
    public static final class MakeConstantBooleanList {
        @Specialization
        public static PList perform(boolean[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage = new BoolSequenceStorage(PythonUtils.arrayCopyOf(array, array.length));
            return PFactory.createList(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = double[].class, dimensions = 0)
    public static final class MakeConstantDoubleList {
        @Specialization
        public static PList perform(double[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage = new DoubleSequenceStorage(PythonUtils.arrayCopyOf(array, array.length));
            return PFactory.createList(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = Object[].class, dimensions = 0)
    public static final class MakeConstantObjectList {
        @Specialization
        public static PList perform(Object[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage = new ObjectSequenceStorage(PythonUtils.arrayCopyOf(array, array.length));
            return PFactory.createList(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int[].class, dimensions = 0)
    public static final class MakeConstantIntTuple {
        @Specialization
        public static PTuple perform(int[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage = new IntSequenceStorage(array);
            return PFactory.createTuple(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = long[].class, dimensions = 0)
    public static final class MakeConstantLongTuple {
        @Specialization
        public static PTuple perform(long[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage = new LongSequenceStorage(array);
            return PFactory.createTuple(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = boolean[].class, dimensions = 0)
    public static final class MakeConstantBooleanTuple {
        @Specialization
        public static PTuple perform(boolean[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage = new BoolSequenceStorage(array);
            return PFactory.createTuple(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = double[].class, dimensions = 0)
    public static final class MakeConstantDoubleTuple {
        @Specialization
        public static PTuple perform(double[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage = new DoubleSequenceStorage(array);
            return PFactory.createTuple(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = Object[].class, dimensions = 0)
    public static final class MakeConstantObjectTuple {
        @Specialization
        public static PTuple perform(Object[] array,
                        @Bind PBytecodeDSLRootNode rootNode) {
            SequenceStorage storage;
            if (rootNode.getLanguage().isSingleContext()) {
                storage = new ObjectSequenceStorage(array, array.length);
            } else {
                /*
                 * In multi-context mode, even if we started with context-independent objects, they
                 * can get replaced with context-dependent ones when using the C API (i.e.
                 * TruffleString gets "inflated" to PString). So we need to copy.
                 */
                storage = new ObjectSequenceStorage(PythonUtils.arrayCopyOf(array, array.length));
            }
            return PFactory.createTuple(rootNode.getLanguage(), storage);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class MakeSlice {

        @Specialization
        public static Object doIII(int start, int end, int step,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createIntSlice(rootNode.getLanguage(), start, end, step);
        }

        @Specialization
        public static Object doNIN(PNone start, int end, PNone step,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createIntSlice(rootNode.getLanguage(), 0, end, 1, true, true);
        }

        @Specialization
        public static Object doIIN(int start, int end, PNone step,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createIntSlice(rootNode.getLanguage(), start, end, 1, false, true);
        }

        @Specialization
        public static Object doNII(PNone start, int end, int step,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createIntSlice(rootNode.getLanguage(), 0, end, step, true, false);
        }

        @Specialization
        @InliningCutoff
        public static Object doGeneric(Object start, Object end, Object step,
                        @Bind PBytecodeDSLRootNode rootNode) {
            return PFactory.createObjectSlice(rootNode.getLanguage(), start, end, step);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = TruffleString[].class, dimensions = 0, specifyAtEnd = true)
    public static final class MakeKeywords {
        @Specialization
        public static PKeyword[] perform(@Variadic Object[] values, TruffleString[] keys) {
            CompilerAsserts.partialEvaluationConstant(keys.length);
            PKeyword[] result = new PKeyword[keys.length];
            for (int i = 0; i < keys.length; i++) {
                result[i] = new PKeyword(keys[i], values[i]);
            }
            return result;
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class MappingToKeywords {
        @Specialization
        public static PKeyword[] perform(Object sourceCollection,
                        @Bind Node inliningTarget,
                        @Cached ExpandKeywordStarargsNode expandKeywordStarargsNode,
                        @Cached PRaiseNode raise) {
            return expandKeywordStarargsNode.execute(inliningTarget, sourceCollection);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class MakeDict {
        @Specialization(guards = "entries == 0")
        public static PDict empty(VirtualFrame frame, int entries, @Variadic Object[] keysAndValues,
                        @Bind PBytecodeDSLRootNode rootNode) {
            // creates a dict with empty hashing storage
            return PFactory.createDict(rootNode.getLanguage());
        }

        @Specialization
        @StoreBytecodeIndex
        public static PDict empty(VirtualFrame frame, int entries, @Variadic Object[] keysAndValues,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind Node inliningTarget,
                        @Cached PyObjectHashNode hashNode,
                        @Cached ObjectHashMap.PutNode putNode,
                        @Cached DictNodes.UpdateNode updateNode) {
            if (keysAndValues.length != entries * 2) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            EconomicMapStorage map = EconomicMapStorage.create(entries);
            PDict dict = PFactory.createDict(rootNode.getLanguage(), map);
            for (int i = 0; i < entries; i++) {
                Object key = keysAndValues[i * 2];
                Object value = keysAndValues[i * 2 + 1];
                // Each entry represents either a k: v pair or a **splats. splats have no key.
                if (key == PNone.NO_VALUE) {
                    updateNode.execute(frame, dict, value);
                    map = (EconomicMapStorage) dict.getDictStorage();
                } else {
                    long hash = hashNode.execute(frame, inliningTarget, key);
                    map = (EconomicMapStorage) putNode.putAssumingStableStorage(frame, inliningTarget, map, key, hash, value);
                    dict.setDictStorage(map);
                }
            }
            return dict;
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class SetDictItem {
        @Specialization
        public static void perform(VirtualFrame frame, PDict item, Object key, Object value,
                        @Bind Node inliningTarget,
                        @Cached SetItemNode setItem) {
            setItem.execute(frame, inliningTarget, item, key, value);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class SetItem {
        @Specialization
        public static void doIt(VirtualFrame frame, Object value, Object primary, Object slice,
                        @Bind Node inliningTarget,
                        @Shared @Cached PyObjectSetItem setItemNode) {
            setItemNode.execute(frame, inliningTarget, primary, slice, value);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    @ImportStatic({PGuards.class})
    public static final class UnpackToLocals2 {
        @ForceQuickening
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isIntStorage(storage)", "storage.length() == 2"})
        public static void doIntStorage(VirtualFrame localFrame, LocalAccessor target1, LocalAccessor target2, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage) {
            int[] values = ((IntSequenceStorage) storage).getInternalIntArray();
            target1.setInt(bytecode, localFrame, values[0]);
            target2.setInt(bytecode, localFrame, values[1]);
        }

        @ForceQuickening
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isObjectStorage(storage)", "storage.length() == 2"})
        public static void doObjectStorage(VirtualFrame localFrame, LocalAccessor target1, LocalAccessor target2, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage) {
            Object[] values = ((ObjectSequenceStorage) storage).getInternalObjectArray();
            target1.setObject(bytecode, localFrame, values[0]);
            target2.setObject(bytecode, localFrame, values[1]);
        }

        @ForceQuickening
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isDoubleStorage(storage)", "storage.length() == 2"})
        public static void doDoubleStorage(VirtualFrame localFrame, LocalAccessor target1, LocalAccessor target2, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage) {
            double[] values = ((DoubleSequenceStorage) storage).getInternalDoubleArray();
            target1.setDouble(bytecode, localFrame, values[0]);
            target2.setDouble(bytecode, localFrame, values[1]);
        }

        @ExplodeLoop
        @Specialization(guards = "isBuiltinSequence(sequence)")
        public static void doUnpackSequence(VirtualFrame localFrame, LocalAccessor target1, LocalAccessor target2, PSequence sequence,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            SequenceStorage storage = getSequenceStorageNode.execute(inliningTarget, sequence);
            int len = storage.length();
            if (len != 2) {
                throw UnpackToLocals.raiseError(inliningTarget, raiseNode, len, 2);
            }
            Object value1 = getItemNode.execute(inliningTarget, storage, 0);
            Object value2 = getItemNode.execute(inliningTarget, storage, 1);
            target1.setObject(bytecode, localFrame, value1);
            target2.setObject(bytecode, localFrame, value2);
        }

        @StoreBytecodeIndex
        @Specialization
        @InliningCutoff
        public static void doUnpackIterable(VirtualFrame virtualFrame, LocalAccessor target1, LocalAccessor target2, Object collection,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode getNextNode,
                        @Cached IsBuiltinObjectProfile notIterableProfile,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            Object iterator = UnpackToLocals.getIterator(virtualFrame, collection, inliningTarget, getIter, notIterableProfile, raiseNode);
            Object value1 = UnpackToLocals.extractItem(virtualFrame, inliningTarget, 2, 0, iterator, getNextNode, raiseNode);
            Object value2 = UnpackToLocals.extractItem(virtualFrame, inliningTarget, 2, 1, iterator, getNextNode, raiseNode);
            UnpackToLocals.verifyIteratorExhausted(virtualFrame, inliningTarget, 2, iterator, getNextNode, raiseNode);
            target1.setObject(bytecode, virtualFrame, value1);
            target2.setObject(bytecode, virtualFrame, value2);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    @ImportStatic({PGuards.class})
    public static final class UnpackToLocals3 {
        @ForceQuickening
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isIntStorage(storage)", "storage.length() == 3"})
        public static void doIntStorage(VirtualFrame localFrame, LocalAccessor target1, LocalAccessor target2, LocalAccessor target3, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage) {
            int[] values = ((IntSequenceStorage) storage).getInternalIntArray();
            target1.setInt(bytecode, localFrame, values[0]);
            target2.setInt(bytecode, localFrame, values[1]);
            target3.setInt(bytecode, localFrame, values[2]);
        }

        @ForceQuickening
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isObjectStorage(storage)", "storage.length() == 3"})
        public static void doObjectStorage(VirtualFrame localFrame, LocalAccessor target1, LocalAccessor target2, LocalAccessor target3, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage) {
            Object[] values = ((ObjectSequenceStorage) storage).getInternalObjectArray();
            target1.setObject(bytecode, localFrame, values[0]);
            target2.setObject(bytecode, localFrame, values[1]);
            target3.setObject(bytecode, localFrame, values[2]);
        }

        @ForceQuickening
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isDoubleStorage(storage)", "storage.length() == 3"})
        public static void doDoubleStorage(VirtualFrame localFrame, LocalAccessor target1, LocalAccessor target2, LocalAccessor target3, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage) {
            double[] values = ((DoubleSequenceStorage) storage).getInternalDoubleArray();
            target1.setDouble(bytecode, localFrame, values[0]);
            target2.setDouble(bytecode, localFrame, values[1]);
            target3.setDouble(bytecode, localFrame, values[2]);
        }

        @Specialization(guards = "isBuiltinSequence(sequence)")
        public static void doUnpackSequence(VirtualFrame localFrame, LocalAccessor target1, LocalAccessor target2, LocalAccessor target3, PSequence sequence,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            SequenceStorage storage = getSequenceStorageNode.execute(inliningTarget, sequence);
            int len = storage.length();
            if (len != 3) {
                throw UnpackToLocals.raiseError(inliningTarget, raiseNode, len, 3);
            }
            Object value1 = getItemNode.execute(inliningTarget, storage, 0);
            Object value2 = getItemNode.execute(inliningTarget, storage, 1);
            Object value3 = getItemNode.execute(inliningTarget, storage, 2);
            target1.setObject(bytecode, localFrame, value1);
            target2.setObject(bytecode, localFrame, value2);
            target3.setObject(bytecode, localFrame, value3);
        }

        @Specialization
        @InliningCutoff
        public static void doUnpackIterable(VirtualFrame virtualFrame, LocalAccessor target1, LocalAccessor target2, LocalAccessor target3, Object collection,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode getNextNode,
                        @Cached IsBuiltinObjectProfile notIterableProfile,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            Object iterator = UnpackToLocals.getIterator(virtualFrame, collection, inliningTarget, getIter, notIterableProfile, raiseNode);
            Object value1 = UnpackToLocals.extractItem(virtualFrame, inliningTarget, 3, 0, iterator, getNextNode, raiseNode);
            Object value2 = UnpackToLocals.extractItem(virtualFrame, inliningTarget, 3, 1, iterator, getNextNode, raiseNode);
            Object value3 = UnpackToLocals.extractItem(virtualFrame, inliningTarget, 3, 2, iterator, getNextNode, raiseNode);
            UnpackToLocals.verifyIteratorExhausted(virtualFrame, inliningTarget, 3, iterator, getNextNode, raiseNode);
            target1.setObject(bytecode, virtualFrame, value1);
            target2.setObject(bytecode, virtualFrame, value2);
            target3.setObject(bytecode, virtualFrame, value3);
        }
    }

    /**
     * This operation is used to implement destructing assignment where the rhs should be fully
     * evaluated and unpacked into temporary variables and then assigned to the targets.
     */
    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalRangeAccessor.class)
    @ImportStatic({PGuards.class})
    public static final class UnpackToLocals {
        @ForceQuickening
        @ExplodeLoop
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isIntStorage(storage)", "storage.length() == count"})
        public static void doIntStorage(VirtualFrame localFrame, LocalRangeAccessor results, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage,
                        @Bind("results.getLength()") int count) {
            CompilerAsserts.partialEvaluationConstant(count);
            int[] values = ((IntSequenceStorage) storage).getInternalIntArray();
            for (int i = 0; i < count; i++) {
                results.setInt(bytecode, localFrame, i, values[i]);
            }
        }

        @ForceQuickening
        @ExplodeLoop
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isObjectStorage(storage)", "storage.length() == count"})
        public static void doObjectStorage(VirtualFrame localFrame, LocalRangeAccessor results, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage,
                        @Bind("results.getLength()") int count) {
            CompilerAsserts.partialEvaluationConstant(count);
            Object[] values = ((ObjectSequenceStorage) storage).getInternalObjectArray();
            for (int i = 0; i < count; i++) {
                results.setObject(bytecode, localFrame, i, values[i]);
            }
        }

        @ForceQuickening
        @ExplodeLoop
        @Specialization(guards = {"isBuiltinSequence(sequence)", "isDoubleStorage(storage)", "storage.length() == count"})
        public static void doDoubleStorage(VirtualFrame localFrame, LocalRangeAccessor results, PTupleListBase sequence,
                        @Bind BytecodeNode bytecode,
                        @Bind("sequence.getSequenceStorage()") SequenceStorage storage,
                        @Bind("results.getLength()") int count) {
            CompilerAsserts.partialEvaluationConstant(count);
            double[] values = ((DoubleSequenceStorage) storage).getInternalDoubleArray();
            for (int i = 0; i < count; i++) {
                results.setDouble(bytecode, localFrame, i, values[i]);
            }
        }

        @ExplodeLoop
        @Specialization(guards = "isBuiltinSequence(sequence)")
        public static void doUnpackSequence(VirtualFrame localFrame, LocalRangeAccessor results, PSequence sequence,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            SequenceStorage storage = getSequenceStorageNode.execute(inliningTarget, sequence);
            int len = storage.length();
            int count = results.getLength();
            CompilerAsserts.partialEvaluationConstant(count);

            if (len != count) {
                throw raiseError(inliningTarget, raiseNode, len, count);
            }

            for (int i = 0; i < count; i++) {
                results.setObject(bytecode, localFrame, i, getItemNode.execute(inliningTarget, storage, i));
            }
        }

        @InliningCutoff
        private static PException raiseError(Node inliningTarget, PRaiseNode raiseNode, int len, int count) {
            if (len < count) {
                throw raiseNotEnoughValues(inliningTarget, raiseNode, count, len);
            } else {
                throw raiseTooManyValues(inliningTarget, raiseNode, count);
            }
        }

        @StoreBytecodeIndex
        @Specialization
        @InliningCutoff
        public static void doUnpackIterable(VirtualFrame virtualFrame, LocalRangeAccessor results, Object collection,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode getNextNode,
                        @Cached IsBuiltinObjectProfile notIterableProfile,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            int count = results.getLength();
            CompilerAsserts.partialEvaluationConstant(count);
            Object iterator = getIterator(virtualFrame, collection, inliningTarget, getIter, notIterableProfile, raiseNode);
            extractItems(virtualFrame, inliningTarget, bytecode, getNextNode, raiseNode, iterator, results, count);
            verifyIteratorExhausted(virtualFrame, inliningTarget, count, iterator, getNextNode, raiseNode);
        }

        private static void verifyIteratorExhausted(VirtualFrame virtualFrame, Node inliningTarget, int expected, Object iterator, PyIterNextNode getNextNode, PRaiseNode raiseNode) {
            try {
                getNextNode.execute(virtualFrame, inliningTarget, iterator);
            } catch (IteratorExhausted e) {
                return;
            }
            throw raiseTooManyValues(inliningTarget, raiseNode, expected);
        }

        @ExplodeLoop
        private static void extractItems(VirtualFrame virtualFrame, Node inliningTarget, BytecodeNode bytecode, PyIterNextNode getNextNode, PRaiseNode raiseNode, Object iterator,
                        LocalRangeAccessor results, int count) {
            CompilerAsserts.partialEvaluationConstant(count);
            for (int i = 0; i < count; i++) {
                Object value = extractItem(virtualFrame, inliningTarget, count, i, iterator, getNextNode, raiseNode);
                results.setObject(bytecode, virtualFrame, i, value);
            }
        }

        private static Object getIterator(VirtualFrame frame, Object collection, Node inliningTarget, PyObjectGetIter getIter,
                        IsBuiltinObjectProfile notIterableProfile, PRaiseNode raiseNode) {
            try {
                return getIter.execute(frame, inliningTarget, collection);
            } catch (PException e) {
                e.expectTypeError(inliningTarget, notIterableProfile);
                throw raiseNotIterableError(collection, inliningTarget, raiseNode);
            }
        }

        private static Object extractItem(VirtualFrame virtualFrame, Node inliningTarget, int expected, int index, Object iterator, PyIterNextNode getNextNode, PRaiseNode raiseNode) {
            try {
                return getNextNode.execute(virtualFrame, inliningTarget, iterator);
            } catch (IteratorExhausted e) {
                throw raiseNotEnoughValues(inliningTarget, raiseNode, expected, index);
            }
        }

        @InliningCutoff
        private static PException raiseNotIterableError(Object collection, Node inliningTarget, PRaiseNode raiseNode) {
            throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.CANNOT_UNPACK_NON_ITERABLE, collection);
        }

        @InliningCutoff
        private static PException raiseTooManyValues(Node inliningTarget, PRaiseNode raiseNode, int count) {
            throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.TOO_MANY_VALUES_TO_UNPACK, count);
        }

        @InliningCutoff
        private static PException raiseNotEnoughValues(Node inliningTarget, PRaiseNode raiseNode, int expected, int actual) {
            throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK, expected, actual);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    @ConstantOperand(type = LocalRangeAccessor.class)
    @ImportStatic({PGuards.class})
    public static final class UnpackStarredToLocals {
        @Specialization(guards = "isBuiltinSequence(sequence)")
        public static void doUnpackSequence(VirtualFrame localFrame,
                        int starIndex,
                        LocalRangeAccessor results,
                        PSequence sequence,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind BytecodeNode bytecode,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            int resultsLength = results.getLength();
            int countBefore = starIndex;
            int countAfter = resultsLength - starIndex - 1;

            SequenceStorage storage = getSequenceStorageNode.execute(inliningTarget, sequence);
            int len = storage.length();

            int starLen = len - resultsLength + 1;
            if (starLen < 0) {
                throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK_EX, countBefore + countAfter, len);
            }

            copyToLocalsFromSequence(storage, 0, 0, countBefore, results, localFrame, inliningTarget, bytecode, getItemNode);
            PList starList = PFactory.createList(rootNode.getLanguage(), getItemSliceNode.execute(storage, countBefore, countBefore + starLen, 1, starLen));
            results.setObject(bytecode, localFrame, starIndex, starList);
            copyToLocalsFromSequence(storage, starIndex + 1, len - countAfter, countAfter, results, localFrame, inliningTarget, bytecode, getItemNode);
        }

        @StoreBytecodeIndex
        @Specialization
        @InliningCutoff
        public static void doUnpackIterable(VirtualFrame frame,
                        int starIndex,
                        LocalRangeAccessor results,
                        Object collection,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode getNextNode,
                        @Cached IsBuiltinObjectProfile notIterableProfile,
                        @Cached ListNodes.ConstructListNode constructListNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind BytecodeNode bytecode,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            int resultsLength = results.getLength();
            int countBefore = starIndex;
            int countAfter = resultsLength - starIndex - 1;

            Object iterator;
            try {
                iterator = getIter.execute(frame, inliningTarget, collection);
            } catch (PException e) {
                e.expectTypeError(inliningTarget, notIterableProfile);
                throw PRaiseNode.raiseStatic(inliningTarget, TypeError, ErrorMessages.CANNOT_UNPACK_NON_ITERABLE, collection);
            }

            copyToLocalsFromIterator(frame, inliningTarget, iterator, countBefore, results, bytecode, countBefore + countAfter, getNextNode, raiseNode);

            PList starAndAfter = constructListNode.execute(frame, iterator);
            SequenceStorage storage = starAndAfter.getSequenceStorage();
            int lenAfter = storage.length();
            if (lenAfter < countAfter) {
                throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK_EX, countBefore + countAfter, countBefore + lenAfter);
            }
            if (countAfter == 0) {
                results.setObject(bytecode, frame, starIndex, starAndAfter);
            } else {
                int starLen = lenAfter - countAfter;
                PList starList = PFactory.createList(rootNode.getLanguage(), getItemSliceNode.execute(storage, 0, starLen, 1, starLen));
                results.setObject(bytecode, frame, starIndex, starList);

                copyToLocalsFromSequence(storage, starIndex + 1, starLen, countAfter, results, frame, inliningTarget, bytecode, getItemNode);
            }
        }

        @ExplodeLoop
        private static void copyToLocalsFromIterator(VirtualFrame frame, Node inliningTarget, Object iterator, int length, LocalRangeAccessor results,
                        BytecodeNode bytecode, int requiredLength,
                        PyIterNextNode getNextNode, PRaiseNode raiseNode) {
            CompilerAsserts.partialEvaluationConstant(length);
            for (int i = 0; i < length; i++) {
                try {
                    Object item = getNextNode.execute(frame, inliningTarget, iterator);
                    results.setObject(bytecode, frame, i, item);
                } catch (IteratorExhausted e) {
                    throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK_EX, requiredLength, i);
                }
            }
        }

        @ExplodeLoop
        private static void copyToLocalsFromSequence(SequenceStorage storage, int runOffset, int offset, int length, LocalRangeAccessor run,
                        VirtualFrame localFrame, Node inliningTarget, BytecodeNode bytecode, SequenceStorageNodes.GetItemScalarNode getItemNode) {
            CompilerAsserts.partialEvaluationConstant(length);
            for (int i = 0; i < length; i++) {
                run.setObject(bytecode, localFrame, runOffset + i, getItemNode.execute(inliningTarget, storage, offset + i));
            }
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class Le {
        @Specialization
        public static boolean cmp(int left, int right) {
            return left <= right;
        }

        @Specialization
        public static boolean cmp(long left, long right) {
            return left <= right;
        }

        @Specialization
        public static boolean cmp(char left, char right) {
            return left <= right;
        }

        @Specialization
        public static boolean cmp(byte left, byte right) {
            return left <= right;
        }

        @Specialization
        public static boolean cmp(double left, double right) {
            return left <= right;
        }

        @Specialization
        public static boolean cmp(int left, double right) {
            return left <= right;
        }

        @Specialization
        public static boolean cmp(double left, int right) {
            return left <= right;
        }

        @Specialization
        @InliningCutoff
        @StoreBytecodeIndex
        public static Object doGeneric(VirtualFrame frame, Object left, Object right,
                        @Cached GenericRichCompare richCompareNode) {
            return richCompareNode.execute(frame, left, right, RichCmpOp.Py_LE);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class Lt {
        @Specialization
        public static boolean cmp(int left, int right) {
            return left < right;
        }

        @Specialization
        public static boolean cmp(long left, long right) {
            return left < right;
        }

        @Specialization
        public static boolean cmp(char left, char right) {
            return left < right;
        }

        @Specialization
        public static boolean cmp(byte left, byte right) {
            return left < right;
        }

        @Specialization
        public static boolean cmp(double left, double right) {
            return left < right;
        }

        @Specialization
        public static boolean cmp(int left, double right) {
            return left < right;
        }

        @Specialization
        public static boolean cmp(double left, int right) {
            return left < right;
        }

        @Specialization
        @InliningCutoff
        @StoreBytecodeIndex
        public static Object doGeneric(VirtualFrame frame, Object left, Object right,
                        @Cached GenericRichCompare richCompareNode) {
            return richCompareNode.execute(frame, left, right, RichCmpOp.Py_LT);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class Ge {
        @Specialization
        public static boolean cmp(int left, int right) {
            return left >= right;
        }

        @Specialization
        public static boolean cmp(long left, long right) {
            return left >= right;
        }

        @Specialization
        public static boolean cmp(char left, char right) {
            return left >= right;
        }

        @Specialization
        public static boolean cmp(byte left, byte right) {
            return left >= right;
        }

        @Specialization
        public static boolean cmp(double left, double right) {
            return left >= right;
        }

        @Specialization
        public static boolean cmp(int left, double right) {
            return left >= right;
        }

        @Specialization
        public static boolean cmp(double left, int right) {
            return left >= right;
        }

        @Specialization
        @InliningCutoff
        @StoreBytecodeIndex
        public static Object doGeneric(VirtualFrame frame, Object left, Object right,
                        @Cached GenericRichCompare richCompareNode) {
            return richCompareNode.execute(frame, left, right, RichCmpOp.Py_GE);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class Gt {
        @Specialization
        public static boolean cmp(int left, int right) {
            return left > right;
        }

        @Specialization
        public static boolean cmp(long left, long right) {
            return left > right;
        }

        @Specialization
        public static boolean cmp(char left, char right) {
            return left > right;
        }

        @Specialization
        public static boolean cmp(byte left, byte right) {
            return left > right;
        }

        @Specialization
        public static boolean cmp(double left, double right) {
            return left > right;
        }

        @Specialization
        public static boolean cmp(int left, double right) {
            return left > right;
        }

        @Specialization
        public static boolean cmp(double left, int right) {
            return left > right;
        }

        @Specialization
        @InliningCutoff
        @StoreBytecodeIndex
        public static final Object doGeneric(VirtualFrame frame, Object left, Object right,
                        @Cached GenericRichCompare richCompareNode) {
            return richCompareNode.execute(frame, left, right, RichCmpOp.Py_GT);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class Eq {
        @Specialization
        public static boolean cmp(int left, int right) {
            return left == right;
        }

        @Specialization
        public static boolean cmp(long left, long right) {
            return left == right;
        }

        @Specialization
        public static boolean cmp(char left, char right) {
            return left == right;
        }

        @Specialization
        public static boolean cmp(byte left, byte right) {
            return left == right;
        }

        @Specialization
        public static boolean cmp(double left, double right) {
            return left == right;
        }

        @Specialization
        public static boolean cmp(TruffleString left, TruffleString right,
                        @Cached TruffleString.EqualNode equalNode) {
            return equalNode.execute(left, right, PythonUtils.TS_ENCODING);
        }

        @Specialization
        public static boolean cmp(int left, double right) {
            return left == right;
        }

        @Specialization
        public static boolean cmp(double left, int right) {
            return left == right;
        }

        @Specialization
        @InliningCutoff
        @StoreBytecodeIndex
        public static Object doGeneric(VirtualFrame frame, Object left, Object right,
                        @Cached GenericRichCompare richCompareNode) {
            return richCompareNode.execute(frame, left, right, RichCmpOp.Py_EQ);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class Ne {
        @Specialization
        public static boolean cmp(int left, int right) {
            return left != right;
        }

        @Specialization
        public static boolean cmp(long left, long right) {
            return left != right;
        }

        @Specialization
        public static boolean cmp(char left, char right) {
            return left != right;
        }

        @Specialization
        public static boolean cmp(byte left, byte right) {
            return left != right;
        }

        @Specialization
        public static boolean cmp(double left, double right) {
            return left != right;
        }

        @Specialization
        public static boolean cmp(TruffleString left, TruffleString right,
                        @Cached TruffleString.EqualNode equalNode) {
            return !equalNode.execute(left, right, PythonUtils.TS_ENCODING);
        }

        @Specialization
        public static boolean cmp(int left, double right) {
            return left != right;
        }

        @Specialization
        public static boolean cmp(double left, int right) {
            return left != right;
        }

        @Specialization
        @InliningCutoff
        @StoreBytecodeIndex
        public static Object doGeneric(VirtualFrame frame, Object left, Object right,
                        @Cached GenericRichCompare richCompareNode) {
            return richCompareNode.execute(frame, left, right, RichCmpOp.Py_NE);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    @ConstantOperand(type = TruffleString[].class, dimensions = 0)
    @ConstantOperand(type = int.class)
    public static final class Import {
        @Specialization
        @InliningCutoff
        public static Object doImport(VirtualFrame frame, TruffleString name, TruffleString[] fromList, int level,
                        @Cached ImportNode node) {
            return node.execute(frame, name, PArguments.getGlobalsNoCast(frame), fromList, level);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    public static final class ImportFrom {
        @Specialization
        @InliningCutoff
        public static Object doImport(VirtualFrame frame, TruffleString name, Object module,
                        @Cached ImportFromNode node) {
            return node.execute(frame, module, name);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    @ConstantOperand(type = int.class)
    public static final class ImportStar {
        @Specialization
        @InliningCutoff
        public static void doImport(VirtualFrame frame, TruffleString name, int level,
                        @Cached("create(name, level)") ImportStarNode node) {
            node.execute(frame, name, level);
        }

        @NeverDefault
        static ImportStarNode create(TruffleString name, int level) {
            return ImportStarNode.create();
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class Raise {
        @Specialization
        public static void perform(VirtualFrame frame, Object typeOrExceptionObject, Object cause,
                        @Bind PBytecodeDSLRootNode root,
                        @Cached RaiseNode raiseNode) {
            raiseNode.execute(frame, typeOrExceptionObject, cause, !root.isInternal());
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class Reraise {
        @Specialization
        public static void doPException(PException ex,
                        @Bind BytecodeNode bytecode,
                        @Bind PBytecodeDSLRootNode root) {
            PException pe = ex.getExceptionForReraise(bytecode, !root.isInternal());
            pe.dontTraceOnReraise();
            throw pe;
        }

        @Specialization
        public static void doAbstractTruffleException(AbstractTruffleException ex) {
            throw ex;
        }
    }

    /**
     * Throw is used internally for our try-catch-finally implementation when we need to throw an
     * exception and catch it elsewhere. We don't need to do any of the work done by RaiseNode.
     */
    @Operation(storeBytecodeIndex = false)
    public static final class Throw {
        @Specialization
        public static void doAbstractTruffleException(AbstractTruffleException ex) {
            throw ex;
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class GetCurrentException {
        @Specialization
        public static AbstractTruffleException doPException(VirtualFrame frame) {
            return PArguments.getException(frame);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class SetCurrentException {
        @Specialization
        public static void doPException(VirtualFrame frame, Object ex) {
            PArguments.setException(frame, (AbstractTruffleException) ex);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = boolean.class)
    public static final class SetCurrentGeneratorException {
        @Specialization
        public static void doPException(VirtualFrame frame, LocalAccessor currentGeneratorException, boolean clearGeneratorEx, Object ex,
                        @Bind BytecodeNode bytecode) {
            if (clearGeneratorEx) {
                currentGeneratorException.clear(bytecode, frame);
            } else {
                currentGeneratorException.setObject(bytecode, frame, ex);
            }
            PArguments.setException(frame, (AbstractTruffleException) ex);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class MarkExceptionAsCaught {
        @Specialization
        public static void doPException(VirtualFrame frame, PException ex,
                        @Bind PBytecodeDSLRootNode rootNode) {
            ex.markAsCaught(frame, rootNode);
        }

        @Fallback
        public static void doNothing(@SuppressWarnings("unused") Object ex) {
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class AssertFailed {
        @Specialization
        @InliningCutoff
        public static void doAssertFailed(VirtualFrame frame, Object assertionMessage,
                        @Bind BytecodeNode bytecodeNode) {
            if (assertionMessage == PNone.NO_VALUE) {
                throw PRaiseNode.raiseStatic(bytecodeNode, AssertionError);
            } else {
                throw PRaiseNode.raiseStatic(bytecodeNode, AssertionError, new Object[]{assertionMessage});
            }
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class LoadCell {
        @Specialization
        public static Object doLoadCell(int index, PCell cell,
                        @Bind BytecodeNode bytecodeNode) {
            return checkUnboundCell(cell, index, bytecodeNode);
        }
    }

    /**
     * Attempts to read a value from a dict (argument), and if not present, reads a local cell
     * variable (next argument). The immediate operand is the cell index, so that we can find out
     * the name of the variable for the dict lookup.
     */
    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = int.class)
    public static final class LoadFromDictOrCell {
        @Specialization
        public static Object doLoadCell(VirtualFrame frame, int index, Object locals, PCell cell,
                        @Bind BytecodeNode bytecodeNode,
                        @Bind Node inliningTarget,
                        @Cached ReadFromLocalsNode readLocalsNode) {
            BytecodeDSLCodeUnit co = ((PBytecodeDSLRootNode) bytecodeNode.getRootNode()).getCodeUnit();
            TruffleString name;
            if (index < co.cellvars.length) {
                name = co.cellvars[index];
            } else {
                name = co.freevars[index - co.cellvars.length];
            }
            Object value = readLocalsNode.execute(frame, inliningTarget, locals, name);
            if (value != PNone.NO_VALUE) {
                return value;
            } else {
                return checkUnboundCell(cell, index, bytecodeNode);
            }
        }
    }

    /**
     * Attempts to read a value from a dict (argument), and if not present, reads a global variable
     * of given name (immediate argument).
     */
    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = TruffleString.class)
    public static final class LoadFromDictOrGlobals {
        @Specialization
        public static Object doLoadCell(VirtualFrame frame, TruffleString name, Object dict,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetItem getItemNode,
                        @Cached ReadGlobalOrBuiltinNode readGlobal,
                        @Cached IsBuiltinObjectProfile errorProfile) {
            Object value;
            try {
                value = getItemNode.execute(frame, inliningTarget, dict, name);
            } catch (PException e) {
                e.expect(inliningTarget, KeyError, errorProfile);
                value = readGlobal.execute(frame, name);
            }
            return value;
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class LoadSpecialArgument {
        @Specialization
        public static Object doLoadCell(VirtualFrame frame) {
            return PArguments.getSpecialArgument(frame);
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class StoreCell {
        @Specialization
        public static void doStoreCell(PCell cell, Object value) {
            cell.setRef(value);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalRangeAccessor.class)
    public static final class CreateCells {
        @Specialization
        @ExplodeLoop
        public static void doCreateCells(VirtualFrame frame, LocalRangeAccessor locals,
                        @Bind PBytecodeDSLRootNode rootNode) {
            for (int i = 0; i < locals.getLength(); i++) {
                PCell cell = PFactory.createCell(rootNode.getLanguage(), rootNode.cellEffectivelyFinalAssumptions[i]);
                locals.setObject(rootNode.getBytecodeNode(), frame, i, cell);
            }
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class ClearCell {
        @Specialization
        public static void doClearCell(int index, PCell cell,
                        @Bind BytecodeNode bytecodeNode) {
            checkUnboundCell(cell, index, bytecodeNode);
            cell.clearRef();
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalRangeAccessor.class)
    public static final class InitFreeVars {
        @Specialization
        @ExplodeLoop
        public static void doLoadClosure(VirtualFrame frame, LocalRangeAccessor locals,
                        @Bind BytecodeNode bytecode) {
            PCell[] closure = PArguments.getFunctionObject(frame.getArguments()).getClosure();
            for (int i = 0; i < locals.getLength(); i++) {
                locals.setObject(bytecode, frame, i, closure[i]);
            }
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class MakeCellArray {
        @Specialization
        public static PCell[] doMakeCellArray(@Variadic Object[] cells) {
            return PCell.toCellArray(cells);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class KwargsMerge {
        @Specialization
        public static PDict doMerge(VirtualFrame frame,
                        Object callee,
                        PDict dict,
                        Object toMerge,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecodeNode,
                        @Cached ConcatDictToStorageNode concatNode,
                        @Cached("createFor($node)") BoundaryCallData boundaryCallData,
                        @Cached PRaiseNode raise) {
            try {
                HashingStorage resultStorage = concatNode.execute(frame, dict.getDictStorage(), toMerge);
                dict.setDictStorage(resultStorage);
            } catch (SameDictKeyException e) {
                throw raise.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.S_GOT_MULTIPLE_VALUES_FOR_KEYWORD_ARG,
                                PyObjectFunctionStr.execute(frame, boundaryCallData, callee),
                                e.getKey());
            } catch (NonMappingException e) {
                throw raise.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.ARG_AFTER_MUST_BE_MAPPING,
                                PyObjectFunctionStr.execute(frame, boundaryCallData, callee),
                                toMerge);
            }
            return dict;
        }
    }

    @Operation(storeBytecodeIndex = false)
    @Variadic
    @ImportStatic({PGuards.class})
    public static final class UnpackStarredVariadic {
        public static boolean isListOrTuple(PSequence obj, Node inliningTarget, InlinedConditionProfile isListProfile) {
            return isListProfile.profile(inliningTarget, PGuards.isBuiltinList(obj)) || PGuards.isBuiltinTuple(obj);
        }

        @Specialization(guards = "isListOrTuple(seq, inliningTarget, isListProfile)", limit = "1")
        static Object[] fromListOrTuple(PSequence seq,
                        @Bind Node inliningTarget,
                        @SuppressWarnings("unused") @Cached InlinedConditionProfile isListProfile,
                        @Exclusive @Cached SequenceNodes.GetPSequenceStorageNode getStorage,
                        @Exclusive @Cached SequenceStorageNodes.ToArrayNode toArrayNode) {
            return toArrayNode.execute(inliningTarget, getStorage.execute(inliningTarget, seq));
        }

        @Specialization(guards = "isNoValue(none)")
        static Object[] none(@SuppressWarnings("unused") PNone none) {
            return PythonUtils.EMPTY_OBJECT_ARRAY;
        }

        @StoreBytecodeIndex
        @Fallback
        @InliningCutoff
        public static Object[] doUnpackIterable(VirtualFrame virtualFrame, Object collection,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode getNextNode,
                        @Cached IsBuiltinObjectProfile notIterableProfile,
                        @Cached PRaiseNode raiseNode) {

            Object iterator;
            try {
                iterator = getIter.execute(virtualFrame, inliningTarget, collection);
            } catch (PException e) {
                e.expectTypeError(inliningTarget, notIterableProfile);
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.CANNOT_UNPACK_NON_ITERABLE, collection);
            }
            ArrayBuilder<Object> result = new ArrayBuilder<>();
            while (true) {
                try {
                    Object item = getNextNode.execute(virtualFrame, inliningTarget, iterator);
                    result.add(item);
                } catch (IteratorExhausted e) {
                    LoopNode.reportLoopCount(inliningTarget, result.size());
                    return result.toArray(new Object[0]);
                }
            }
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    @ImportStatic({PGuards.class})
    public static final class UnpackSequence {
        @Specialization(guards = "isBuiltinSequence(sequence)")
        public static Object[] doUnpackSequence(VirtualFrame localFrame, int count, PSequence sequence,
                        @Bind Node inliningTarget,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            CompilerAsserts.partialEvaluationConstant(count);
            SequenceStorage storage = getSequenceStorageNode.execute(inliningTarget, sequence);
            int len = storage.length();
            if (len != count) {
                throw raiseError(inliningTarget, raiseNode, len, count);
            }
            Object[] result = new Object[len];
            for (int i = 0; i < count; i++) {
                result[i] = getItemNode.execute(inliningTarget, storage, i);
            }
            return result;
        }

        @InliningCutoff
        private static PException raiseError(Node inliningTarget, PRaiseNode raiseNode, int len, int count) {
            if (len < count) {
                throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK, count, len);
            } else {
                throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.TOO_MANY_VALUES_TO_UNPACK, count);
            }
        }

        @StoreBytecodeIndex
        @Specialization
        @InliningCutoff
        public static Object[] doUnpackIterable(VirtualFrame virtualFrame,
                        int count,
                        Object collection,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode getNextNode,
                        @Cached IsBuiltinObjectProfile notIterableProfile,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            CompilerAsserts.partialEvaluationConstant(count);
            Object iterator;
            try {
                iterator = getIter.execute(virtualFrame, inliningTarget, collection);
            } catch (PException e) {
                e.expectTypeError(inliningTarget, notIterableProfile);
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.CANNOT_UNPACK_NON_ITERABLE, collection);
            }

            Object[] result = new Object[count];
            for (int i = 0; i < count; i++) {
                try {
                    Object value = getNextNode.execute(virtualFrame, inliningTarget, iterator);
                    result[i] = value;
                } catch (IteratorExhausted e) {
                    throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK, count, i);
                }
            }
            try {
                Object value = getNextNode.execute(virtualFrame, inliningTarget, iterator);
            } catch (IteratorExhausted e) {
                return result;
            }
            throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.TOO_MANY_VALUES_TO_UNPACK, count);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    @ConstantOperand(type = int.class)
    @ImportStatic({PGuards.class})
    public static final class UnpackEx {
        @Specialization(guards = "isBuiltinSequence(sequence)")
        public static Object[] doUnpackSequence(VirtualFrame localFrame,
                        int countBefore,
                        int countAfter,
                        PSequence sequence,
                        @Bind Node inliningTarget,
                        @SuppressWarnings("unused") @Cached GetPythonObjectClassNode getClassNode,
                        @Cached SequenceNodes.GetSequenceStorageNode getSequenceStorageNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            SequenceStorage storage = getSequenceStorageNode.execute(inliningTarget, sequence);
            int len = storage.length();
            int starLen = len - countBefore - countAfter;
            if (starLen < 0) {
                throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK_EX, countBefore + countAfter, len);
            }

            Object[] result = new Object[countBefore + 1 + countAfter];
            copyItemsToArray(inliningTarget, storage, 0, result, 0, countBefore, getItemNode);
            result[countBefore] = PFactory.createList(PythonLanguage.get(inliningTarget), getItemSliceNode.execute(storage, countBefore, countBefore + starLen, 1, starLen));
            copyItemsToArray(inliningTarget, storage, len - countAfter, result, countBefore + 1, countAfter, getItemNode);
            return result;
        }

        @StoreBytecodeIndex
        @Specialization
        @InliningCutoff
        public static Object[] doUnpackIterable(VirtualFrame virtualFrame,
                        int countBefore,
                        int countAfter,
                        Object collection,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetIter getIter,
                        @Cached PyIterNextNode getNextNode,
                        @Cached IsBuiltinObjectProfile notIterableProfile,
                        @Cached ListNodes.ConstructListNode constructListNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            Object iterator;
            try {
                iterator = getIter.execute(virtualFrame, inliningTarget, collection);
            } catch (PException e) {
                e.expectTypeError(inliningTarget, notIterableProfile);
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.CANNOT_UNPACK_NON_ITERABLE, collection);
            }

            Object[] result = new Object[countBefore + 1 + countAfter];
            copyItemsToArray(virtualFrame, inliningTarget, iterator, result, 0, countBefore, countBefore + countAfter, getNextNode, raiseNode);
            PList starAndAfter = constructListNode.execute(virtualFrame, iterator);
            SequenceStorage storage = starAndAfter.getSequenceStorage();
            int lenAfter = storage.length();
            if (lenAfter < countAfter) {
                throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK_EX, countBefore + countAfter, countBefore + lenAfter);
            }
            if (countAfter == 0) {
                result[countBefore] = starAndAfter;
            } else {
                int starLen = lenAfter - countAfter;
                PList starList = PFactory.createList(PythonLanguage.get(inliningTarget), getItemSliceNode.execute(storage, 0, starLen, 1, starLen));
                result[countBefore] = starList;
                copyItemsToArray(inliningTarget, storage, starLen, result, countBefore + 1, countAfter, getItemNode);
            }
            return result;
        }

        private static void copyItemsToArray(VirtualFrame frame, Node inliningTarget, Object iterator, Object[] destination, int destinationOffset, int length, int totalLength,
                        PyIterNextNode getNextNode, PRaiseNode raiseNode) {
            CompilerAsserts.partialEvaluationConstant(destinationOffset);
            CompilerAsserts.partialEvaluationConstant(length);
            CompilerAsserts.partialEvaluationConstant(totalLength);
            for (int i = 0; i < length; i++) {
                try {
                    Object value = getNextNode.execute(frame, inliningTarget, iterator);
                    destination[destinationOffset + i] = value;
                } catch (IteratorExhausted e) {
                    throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.NOT_ENOUGH_VALUES_TO_UNPACK_EX, totalLength, destinationOffset + i);
                }
            }
        }

        private static void copyItemsToArray(Node inliningTarget, SequenceStorage source, int sourceOffset, Object[] destination, int destinationOffset, int length,
                        SequenceStorageNodes.GetItemScalarNode getItemNode) {
            CompilerAsserts.partialEvaluationConstant(destinationOffset);
            CompilerAsserts.partialEvaluationConstant(length);
            for (int i = 0; i < length; i++) {
                destination[destinationOffset + i] = getItemNode.execute(inliningTarget, source, sourceOffset + i);
            }
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ImportStatic({AbstractCallMethodNode.class, CallDispatchers.class, PythonOptions.class, PGuards.class})
    public static final class CallNilaryMethod {
        @ForceQuickening
        @Specialization(guards = {"isSingleContext()", "cachedFunc != null", "hasSimpleSignature(cachedFunc, 0)", "isSameObject(func, cachedFunc)"}, excludeForUncached = true, //
                        assumptions = "cachedFunc.getCodeStableAssumption()", limit = "getCallSiteInlineCacheMaxDepth()")
        public static Object callPFunction(VirtualFrame frame, Object func,
                        @Bind Node inliningTarget,
                        @Cached(value = "asPFunctionOrNull(func)", weak = true) PFunction cachedFunc,
                        @Cached("createDirectCallNodeFor(cachedFunc)") DirectCallNode callNode,
                        @Cached FunctionDirectInvokeNode invokeNode) {
            return invokeNode.execute(frame, inliningTarget, callNode, cachedFunc, PArguments.create(0));
        }

        @Specialization(replaces = "callPFunction")
        public static Object doCall(VirtualFrame frame, Object callable,
                        @Cached CallNode node) {
            return node.execute(frame, callable, PythonUtils.EMPTY_OBJECT_ARRAY, PKeyword.EMPTY_KEYWORDS);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class CallVarargsMethod {
        @Specialization
        public static Object doCall(VirtualFrame frame, Object callable, Object[] args, PKeyword[] keywords,
                        @Cached CallNode node) {
            return node.execute(frame, callable, args, keywords);
        }
    }

    /**
     * Specialized call operation for comprehension code units. These are never built-in functions
     * and never change, so the optimizations in the {@link CallUnaryMethod} operation are neither
     * applicable nor needed.
     */
    @Operation(storeBytecodeIndex = true)
    @ImportStatic(CallDispatchers.class)
    public static final class CallComprehension {
        @Specialization(excludeForUncached = true)
        public static Object doObject(VirtualFrame frame, PFunction callable, Object arg,
                        @Bind Node inliningTarget,
                        @Cached("createDirectCallNodeFor(callable)") DirectCallNode callNode,
                        @Cached CallDispatchers.FunctionDirectInvokeNode invoke) {
            Object[] args = PArguments.create(1);
            args[PArguments.USER_ARGUMENTS_OFFSET] = arg;
            return invoke.execute(frame, inliningTarget, callNode, callable, args);
        }

        @Specialization(replaces = "doObject")
        @InliningCutoff
        public static Object doObjectUncached(VirtualFrame frame, PFunction callable, Object arg) {
            Object[] args = PArguments.create(1);
            args[PArguments.USER_ARGUMENTS_OFFSET] = arg;
            return FunctionIndirectInvokeNode.getUncached().execute(frame, null, callable, args);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class ContextManagerEnter {
        @Specialization
        public static void doEnter(VirtualFrame frame,
                        LocalAccessor exitSetter,
                        LocalAccessor resultSetter,
                        Object contextManager,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached GetClassNode getClass,
                        @Cached LookupSpecialMethodNode.Dynamic lookupEnter,
                        @Cached LookupSpecialMethodNode.Dynamic lookupExit,
                        @Cached CallUnaryMethodNode callEnter,
                        @Cached PRaiseNode raiseNode) {
            Object type = getClass.execute(inliningTarget, contextManager);
            Object enter = lookupEnter.execute(frame, inliningTarget, type, T___ENTER__, contextManager);
            if (enter == PNone.NO_VALUE) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.N_OBJECT_DOES_NOT_SUPPORT_CONTEXT_MANAGER_PROTOCOL, type);
            }
            Object exit = lookupExit.execute(frame, inliningTarget, type, T___EXIT__, contextManager);
            if (exit == PNone.NO_VALUE) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.N_OBJECT_DOES_NOT_SUPPORT_CONTEXT_MANAGER_PROTOCOL_EXIT, type);
            }
            Object result = callEnter.executeObject(frame, enter, contextManager);
            exitSetter.setObject(bytecode, frame, exit);
            resultSetter.setObject(bytecode, frame, result);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class ContextManagerExit {
        @Specialization
        public static void doRegular(VirtualFrame frame, PNone none, Object exit, Object contextManager,
                        @Shared @Cached CallQuaternaryMethodNode callExit) {
            callExit.execute(frame, exit, contextManager, PNone.NONE, PNone.NONE, PNone.NONE);
        }

        @Specialization
        @InliningCutoff
        public static void doExceptional(VirtualFrame frame,
                        Object exception, Object exit, Object contextManager,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached CallQuaternaryMethodNode callExit,
                        @Cached GetClassNode getClass,
                        @Cached ExceptionNodes.GetTracebackNode getTraceback,
                        @Cached PyObjectIsTrueNode isTrue) {
            Object savedExcState = PArguments.getExceptionUnchecked(frame);
            try {
                Object pythonException = exception;
                if (exception instanceof PException pException) {
                    PArguments.setException(frame, pException);
                    pythonException = pException.getEscapedException();
                }
                Object excType = getClass.execute(inliningTarget, pythonException);
                Object excTraceback = getTraceback.execute(inliningTarget, pythonException);
                Object result = callExit.execute(frame, exit, contextManager, excType, pythonException, excTraceback);
                if (!isTrue.execute(frame, result)) {
                    if (exception instanceof PException pException) {
                        PException reraisedException = pException.getExceptionForReraise(inliningTarget, !rootNode.isInternal());
                        reraisedException.dontTraceOnReraise();
                        throw reraisedException;
                    } else if (exception instanceof AbstractTruffleException ate) {
                        throw ate;
                    } else {
                        throw CompilerDirectives.shouldNotReachHere("Exception not on stack");
                    }
                }
            } finally {
                PArguments.setExceptionUnchecked(frame, savedExcState);
            }
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class AsyncContextManagerEnter {
        @Specialization
        @InliningCutoff
        public static void doEnter(VirtualFrame frame,
                        LocalAccessor exitSetter,
                        LocalAccessor resultSetter,
                        Object contextManager,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached GetClassNode getClass,
                        @Cached LookupSpecialMethodNode.Dynamic lookupEnter,
                        @Cached LookupSpecialMethodNode.Dynamic lookupExit,
                        @Cached CallUnaryMethodNode callEnter,
                        @Cached PRaiseNode raiseNode) {
            Object type = getClass.execute(inliningTarget, contextManager);
            Object enter = lookupEnter.execute(frame, inliningTarget, type, T___AENTER__, contextManager);
            if (enter == PNone.NO_VALUE) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.N_OBJECT_DOES_NOT_SUPPORT_THE_ASYNC_CONTEXT_MANAGER_PROTOCOL, type);
            }
            Object exit = lookupExit.execute(frame, inliningTarget, type, T___AEXIT__, contextManager);
            if (exit == PNone.NO_VALUE) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.N_OBJECT_DOES_NOT_SUPPORT_THE_ASYNC_CONTEXT_MANAGER_PROTOCOL_AEXIT, type);
            }
            Object result = callEnter.executeObject(frame, enter, contextManager);
            exitSetter.setObject(bytecode, frame, exit);
            resultSetter.setObject(bytecode, frame, result);
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ImportStatic(PGuards.class)
    public static final class AsyncContextManagerCallExit {
        @Specialization
        @InliningCutoff
        public static Object doRegular(VirtualFrame frame,
                        PNone none, Object exit, Object contextManager,
                        @Shared @Cached CallQuaternaryMethodNode callExit) {
            return callExit.execute(frame, exit, contextManager, PNone.NONE, PNone.NONE, PNone.NONE);
        }

        @Specialization(guards = "!isNone(exception)")
        @InliningCutoff
        public static Object doExceptional(VirtualFrame frame,
                        Object exception, Object exit, Object contextManager,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached CallQuaternaryMethodNode callExit,
                        @Cached GetClassNode getClass,
                        @Cached ExceptionNodes.GetTracebackNode getTraceback,
                        @Cached PyObjectIsTrueNode isTrue) {
            // The exception should be set as the current exception already
            assert exception == PArguments.getException(frame) : String.format("%s != %s", exception, PArguments.getException(frame));
            Object pythonException = exception;
            if (exception instanceof PException) {
                pythonException = ((PException) exception).getEscapedException();
            }
            Object excType = getClass.execute(inliningTarget, pythonException);
            Object excTraceback = getTraceback.execute(inliningTarget, pythonException);
            return callExit.execute(frame, exit, contextManager, excType, pythonException, excTraceback);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class AsyncContextManagerExit {
        /**
         * NB: There is nothing to do after awaiting __exit__(None, None, None), so this operation
         * is only emitted for the case where the context manager exits due to an exception.
         */
        @Specialization
        @InliningCutoff
        public static void doExceptional(VirtualFrame frame,
                        Object exception, Object result,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Cached CallQuaternaryMethodNode callExit,
                        @Cached GetClassNode getClass,
                        @Cached ExceptionNodes.GetTracebackNode getTraceback,
                        @Cached PyObjectIsTrueNode isTrue) {
            if (!isTrue.execute(frame, result)) {
                if (exception instanceof PException) {
                    throw ((PException) exception).getExceptionForReraise(inliningTarget, !rootNode.isInternal());
                } else if (exception instanceof AbstractTruffleException) {
                    throw (AbstractTruffleException) exception;
                } else {
                    throw CompilerDirectives.shouldNotReachHere("Exception not on stack");
                }
            }
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class BuildString {
        @Specialization
        public static Object perform(
                        int length,
                        @Variadic Object[] strings,
                        @Bind Node inliningTarget,
                        @Cached CastToTruffleStringNode castToStringNode,
                        @Cached TruffleStringBuilder.AppendStringNode appendNode,
                        @Cached TruffleStringBuilder.ToStringNode toString,
                        @Cached PRaiseNode raise) {
            var tsb = TruffleStringBuilderUTF32.create(PythonUtils.TS_ENCODING);
            CompilerAsserts.partialEvaluationConstant(length);
            for (int i = 0; i < length; i++) {
                try {
                    appendNode.execute(tsb, castToStringNode.execute(inliningTarget, strings[i]));
                } catch (CannotCastException ex) {
                    // Python should only permit str literals or calls to `format` builtin as
                    // argument to this operation. The `format` builtin already ensures the result
                    // is a Python string.
                    throw CompilerDirectives.shouldNotReachHere(ex);
                }
            }
            return toString.execute(tsb);
        }
    }

    @Operation(storeBytecodeIndex = true)
    public static final class GetLen {
        @Specialization
        public static int doObject(VirtualFrame frame, Object value,
                        @Bind Node inliningTarget,
                        @Cached PyObjectSizeNode sizeNode) {
            return sizeNode.execute(frame, inliningTarget, value);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = long.class)
    public static final class CheckTypeFlags {
        @Specialization
        public static boolean doObject(VirtualFrame frame, long typeFlags, Object value,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Bind("$bytecodeIndex") int bci,
                        @Cached InlinedBranchProfile foreignObjectProfile,
                        @Cached GetTPFlagsNode getTPFlagsNode) {
            if (PGuards.isForeignObject(value)) {
                foreignObjectProfile.enter(inliningTarget);
                bytecode.setBytecodeIndex(frame, bci);
            }
            return (getTPFlagsNode.execute(value) & typeFlags) != 0;
        }
    }

    @Operation(storeBytecodeIndex = true)
    @ImportStatic(BinarySubscript.class)
    public static final class BinarySlice {

        @Specialization(guards = "isBuiltinListOrTuple(sequence)")
        public static Object doIIN(PTupleListBase sequence, int start, int stop, PNone step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached SliceNodes.AdjustIndices adjustIndices,
                        @Shared @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode) {
            return copySlice(inliningTarget, rootNode, sequence, start, stop, 1, adjustIndices, getItemSliceNode);
        }

        @Specialization(guards = "isBuiltinListOrTuple(sequence)")
        public static Object doNIN(PTupleListBase sequence, PNone start, int stop, PNone step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached SliceNodes.AdjustIndices adjustIndices,
                        @Shared @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode) {
            return copySlice(inliningTarget, rootNode, sequence, 0, stop, 1, adjustIndices, getItemSliceNode);
        }

        @Specialization(guards = "isBuiltinListOrTuple(sequence)")
        public static Object doINN(PTupleListBase sequence, int start, PNone stop, PNone step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached SliceNodes.AdjustIndices adjustIndices,
                        @Shared @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode) {
            return copySlice(inliningTarget, rootNode, sequence, start, Integer.MAX_VALUE, 1, adjustIndices, getItemSliceNode);
        }

        @ForceQuickening
        @Specialization(guards = "isBuiltinListOrTuple(sequence)")
        public static Object doNNN(PTupleListBase sequence, PNone start, PNone stop, PNone step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached SliceNodes.AdjustIndices adjustIndices,
                        @Shared @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode) {
            return copySlice(inliningTarget, rootNode, sequence, 0, Integer.MAX_VALUE, 1, adjustIndices, getItemSliceNode);
        }

        @Specialization(guards = "isBuiltinListOrTuple(sequence)")
        public static Object doIII(PTupleListBase sequence, int start, int stop, int step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached SliceNodes.AdjustIndices adjustIndices,
                        @Shared @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode) {
            return copySlice(inliningTarget, rootNode, sequence, start, stop, step, adjustIndices, getItemSliceNode);
        }

        @Specialization(guards = {"isBuiltinListOrTuple(sequence)", "isIntOrNone(start)", "isIntOrNone(stop)"})
        public static Object doIntStep(PTupleListBase sequence, Object start, Object stop, int step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached SliceNodes.AdjustIndices adjustIndices,
                        @Shared @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode) {
            int startIndex = start == PNone.NONE ? (step < 0 ? Integer.MAX_VALUE : 0) : (int) start;
            int stopIndex = stop == PNone.NONE ? (step < 0 ? Integer.MIN_VALUE : Integer.MAX_VALUE) : (int) stop;
            return copySlice(inliningTarget, rootNode, sequence, startIndex, stopIndex, step, adjustIndices, getItemSliceNode);
        }

        @Specialization(guards = "!isBuiltinListOrTuple(receiver)")
        public static Object doGenericIIN(VirtualFrame frame, Object receiver, int start, int stop, PNone step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached GetObjectSlotsNode getSlotsNode,
                        @Shared @Cached PyObjectGetItem.PyObjectGetItemGeneric getItemNode) {
            PIntSlice key = PFactory.createIntSlice(rootNode.getLanguage(), start, stop, 1, false, true);
            return BinarySubscript.doOther(frame, receiver, key, inliningTarget, getSlotsNode, getItemNode);
        }

        @Specialization(guards = "!isBuiltinListOrTuple(receiver)")
        public static Object doGenericNIN(VirtualFrame frame, Object receiver, PNone start, int stop, PNone step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached GetObjectSlotsNode getSlotsNode,
                        @Shared @Cached PyObjectGetItem.PyObjectGetItemGeneric getItemNode) {
            PIntSlice key = PFactory.createIntSlice(rootNode.getLanguage(), 0, stop, 1, true, true);
            return BinarySubscript.doOther(frame, receiver, key, inliningTarget, getSlotsNode, getItemNode);
        }

        @Specialization(guards = "!isBuiltinListOrTuple(receiver)")
        public static Object doGenericINN(VirtualFrame frame, Object receiver, int start, PNone stop, PNone step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached GetObjectSlotsNode getSlotsNode,
                        @Shared @Cached PyObjectGetItem.PyObjectGetItemGeneric getItemNode) {
            PSlice key = PFactory.createObjectSlice(rootNode.getLanguage(), start, stop, step);
            return BinarySubscript.doOther(frame, receiver, key, inliningTarget, getSlotsNode, getItemNode);
        }

        @ForceQuickening
        @Specialization(guards = "!isBuiltinListOrTuple(receiver)")
        public static Object doGenericNNN(VirtualFrame frame, Object receiver, PNone start, PNone stop, PNone step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached GetObjectSlotsNode getSlotsNode,
                        @Shared @Cached PyObjectGetItem.PyObjectGetItemGeneric getItemNode) {
            PSlice key = PFactory.createObjectSlice(rootNode.getLanguage(), start, stop, step);
            return BinarySubscript.doOther(frame, receiver, key, inliningTarget, getSlotsNode, getItemNode);
        }

        @Specialization(guards = "!isBuiltinListOrTuple(receiver)")
        public static Object doGenericIII(VirtualFrame frame, Object receiver, int start, int stop, int step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Shared @Cached GetObjectSlotsNode getSlotsNode,
                        @Shared @Cached PyObjectGetItem.PyObjectGetItemGeneric getItemNode) {
            PIntSlice key = PFactory.createIntSlice(rootNode.getLanguage(), start, stop, step);
            return BinarySubscript.doOther(frame, receiver, key, inliningTarget, getSlotsNode, getItemNode);
        }

        static boolean isIntOrNone(Object value) {
            return value instanceof Integer || value == PNone.NONE;
        }

        static Object copySlice(Node inliningTarget, PBytecodeDSLRootNode rootNode, PTupleListBase sequence, int start, int stop, int step,
                        SliceNodes.AdjustIndices adjustIndices, SequenceStorageNodes.GetItemSliceNode getItemSliceNode) {
            SequenceStorage storage = sequence.getSequenceStorage();
            int length = storage.length();
            // The magnitude of the step can be capped at the largest possible storage length.
            PSlice.SliceInfo slice = adjustIndices.execute(inliningTarget, length, new PSlice.SliceInfo(start, stop, Math.max(step, -Integer.MAX_VALUE)));
            if (slice.step == 1 && slice.start == 0 && slice.stop == length && sequence instanceof PTuple) {
                return sequence;
            }
            SequenceStorage result = getItemSliceNode.execute(storage, slice.start, slice.stop, slice.step, slice.sliceLength);
            PythonLanguage language = rootNode.getLanguage();
            return sequence instanceof PList ? PFactory.createList(language, result) : PFactory.createTuple(language, result);
        }

        @Fallback
        @InliningCutoff
        public static Object doOther(VirtualFrame frame, Object receiver, Object start, Object stop, Object step,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Exclusive @Cached GetObjectSlotsNode getSlotsNode,
                        @Exclusive @Cached PyObjectGetItem.PyObjectGetItemGeneric getItemNode) {
            PSlice key = PFactory.createObjectSlice(rootNode.getLanguage(), start, stop, step);
            return BinarySubscript.doOther(frame, receiver, key, inliningTarget, getSlotsNode, getItemNode);
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ImportStatic(PGuards.class)
    public static final class BinarySubscript {
        static boolean isBuiltinListOrTuple(Object receiver) {
            return receiver instanceof PTupleListBase sequence && (PGuards.isBuiltinTuple(sequence) || PGuards.isBuiltinList(sequence));
        }

        public static boolean isIntBuiltinListOrTuple(PTupleListBase s) {
            return isBuiltinListOrTuple(s) && s.getSequenceStorage() instanceof IntSequenceStorage;
        }

        @Specialization(guards = "isIntBuiltinListOrTuple(list)")
        public static int doIntStorage(PTupleListBase list, int index,
                        @Bind Node inliningTarget,
                        @Shared @Cached InlinedConditionProfile negativeIndexProfile,
                        @Shared @Cached PRaiseNode raiseNode) {
            IntSequenceStorage storage = (IntSequenceStorage) list.getSequenceStorage();
            int normalizedIndex = NormalizeIndexWithBoundsCheckNode.normalizeIntIndex(inliningTarget, index, storage.length(), list, negativeIndexProfile, raiseNode);
            return storage.getIntItemNormalized(normalizedIndex);
        }

        public static boolean isDoubleBuiltinListOrTuple(PTupleListBase s) {
            return isBuiltinListOrTuple(s) && s.getSequenceStorage() instanceof DoubleSequenceStorage;
        }

        @Specialization(guards = "isDoubleBuiltinListOrTuple(list)")
        public static double doDoubleStorage(PTupleListBase list, int index,
                        @Bind Node inliningTarget,
                        @Shared @Cached InlinedConditionProfile negativeIndexProfile,
                        @Shared @Cached PRaiseNode raiseNode) {
            DoubleSequenceStorage storage = (DoubleSequenceStorage) list.getSequenceStorage();
            int normalizedIndex = NormalizeIndexWithBoundsCheckNode.normalizeIntIndex(inliningTarget, index, storage.length(), list, negativeIndexProfile, raiseNode);
            return storage.getDoubleItemNormalized(normalizedIndex);
        }

        @Specialization(replaces = {"doIntStorage", "doDoubleStorage"}, guards = "isBuiltinListOrTuple(list)")
        public static Object doGenericStorage(PTupleListBase list, int index,
                        @Bind Node inliningTarget,
                        @Exclusive @Cached InlinedConditionProfile negativeIndexProfile,
                        @Exclusive @Cached PRaiseNode raiseNode,
                        @Cached GetItemScalarNode getItemScalarNode) {
            SequenceStorage storage = list.getSequenceStorage();
            int normalizedIndex = NormalizeIndexWithBoundsCheckNode.normalizeIntIndex(inliningTarget, index, storage.length(), list, negativeIndexProfile, raiseNode);
            return getItemScalarNode.execute(inliningTarget, storage, normalizedIndex);
        }

        @Specialization(guards = "isBuiltinListOrTuple(sequence)")
        public static Object doIntSlice(PTupleListBase sequence, PIntSlice slice,
                        @Bind Node inliningTarget,
                        @Bind PBytecodeDSLRootNode rootNode,
                        @Cached SliceNodes.AdjustIndices adjustIndices,
                        @Cached SequenceStorageNodes.GetItemSliceNode getItemSliceNode) {
            int step = slice.getIntStep();
            int start = slice.isStartNone() && step < 0 ? Integer.MAX_VALUE : slice.getIntStart();
            return BinarySlice.copySlice(inliningTarget, rootNode, sequence, start, slice.getIntStop(), step, adjustIndices, getItemSliceNode);
        }

        @StoreBytecodeIndex
        @Fallback
        @InliningCutoff
        public static Object doOther(VirtualFrame frame, Object receiver, Object key,
                        @Bind Node inliningTarget,
                        @Cached GetObjectSlotsNode getSlotsNode,
                        @Cached PyObjectGetItem.PyObjectGetItemGeneric getItemNode) {
            TpSlots slots = getSlotsNode.execute(inliningTarget, receiver);
            return getItemNode.execute(frame, inliningTarget, receiver, slots, key);
        }
    }

    /**
     * Prepares for resuming execution after yield: sets up exception context. This needs to be done
     * before yield instrumentation, which needs to be done before receiving the sent value, which
     * may potentially raise an exception passed in
     * {@link com.oracle.graal.python.builtins.objects.generator.ThrowData}.
     */
    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class PreResumeYield {
        @Specialization
        public static Object doObject(VirtualFrame frame, LocalAccessor currentGeneratorException, LocalAccessor savedException, Object sendValue,
                        @Bind BytecodeNode bytecode) {
            if (!savedException.equals(currentGeneratorException)) {
                // We cannot pass `null` as savedException, so savedException ==
                // currentGeneratorException means "no saveException"
                //
                // If we are passed savedException local, it means we are in an except block and the
                // saved exception was fetched from the caller, so what we do is that we override it
                // to the new caller passed exception state (possibly null meaning we need to fetch
                // it via stack-walking if needed).
                Object callerExceptionState = PArguments.getExceptionUnchecked(frame.getArguments());
                savedException.setObject(bytecode, frame, callerExceptionState);
            }

            // The generator's exception overrides the exception state passed from the caller
            // GraalPy AST nodes assume that current frame's arguments contain the current exception
            // (or null meaning that stack-walk is required to get it).
            // see also RootNodeCompiler#generatorExceptionStateLocal
            if (!currentGeneratorException.isCleared(bytecode, frame)) {
                Object currentGenEx = currentGeneratorException.getObject(bytecode, frame);
                if (currentGenEx != null) {
                    PArguments.setExceptionUnchecked(frame, currentGenEx);
                }
            }

            return sendValue;
        }
    }

    /**
     * Wraps {@link ResumeYield} to trace the resume event.
     */
    @Instrumentation(storeBytecodeIndex = true)
    public static final class ResumeInstrumentedYield {
        @Specialization
        public static Object doObject(VirtualFrame frame, Object sendValue,
                        @Bind PBytecodeDSLRootNode root,
                        @Bind BytecodeNode bytecode,
                        @Bind("$bytecodeIndex") int bci) {
            root.resetInstrumentationDataForResume(frame, bytecode, bci);
            root.traceOrProfileCall(frame, bytecode, bci);
            return sendValue;
        }
    }

    /**
     * Resumes execution after yield.
     */
    @Operation(storeBytecodeIndex = false)
    public static final class ResumeYield {
        @Specialization
        public static Object doObject(Object sendValue,
                        @Cached GetSendValueNode getSendValue) {
            return getSendValue.execute(sendValue);
        }
    }

    /**
     * Used in implementation of {@code yield from}
     */
    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class YieldFromSend {
        private static final TruffleString T_SEND = tsLiteral("send");

        @Specialization(excludeForUncached = true)
        static boolean doGenerator(VirtualFrame virtualFrame,
                        LocalAccessor yieldedValue,
                        LocalAccessor returnedValue,
                        PGenerator generator,
                        Object arg,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached CommonGeneratorBuiltins.SendNode sendNode,
                        @Exclusive @Cached IsBuiltinObjectProfile stopIterationProfile,
                        @Exclusive @Cached PyGenFetchStopIterationValue getValue) {
            try {
                Object value = sendNode.execute(virtualFrame, generator, arg);
                yieldedValue.setObject(bytecode, virtualFrame, value);
                return false;
            } catch (PException e) {
                handleException(virtualFrame, e, inliningTarget, bytecode, stopIterationProfile, getValue, returnedValue);
                return true;
            }
        }

        static boolean hasIterSlot(TpSlots slots) {
            return PyIterCheckNode.checkSlots(slots);
        }

        @Specialization(guards = "hasIterSlot(slots)", limit = "1")
        static boolean doIterator(VirtualFrame virtualFrame,
                        LocalAccessor yieldedValue,
                        LocalAccessor returnedValue,
                        Object iter,
                        @SuppressWarnings("unused") PNone arg,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @SuppressWarnings("unused") @Cached GetObjectSlotsNode getSlots,
                        @Bind("getSlots.execute(inliningTarget, iter)") TpSlots slots,
                        @Cached CallSlotTpIterNextNode callIterNext,
                        @Exclusive @Cached InlinedBranchProfile exhaustedNoException,
                        @Exclusive @Cached IsBuiltinObjectProfile stopIterationProfile,
                        @Exclusive @Cached PyGenFetchStopIterationValue getValue) {
            try {
                Object value = callIterNext.execute(virtualFrame, inliningTarget, slots.tp_iternext(), iter);
                yieldedValue.setObject(bytecode, virtualFrame, value);
                return false;
            } catch (IteratorExhausted e) {
                exhaustedNoException.enter(inliningTarget);
                returnedValue.setObject(bytecode, virtualFrame, PNone.NONE);
                return true;
            } catch (PException e) {
                handleException(virtualFrame, e, inliningTarget, bytecode, stopIterationProfile, getValue, returnedValue);
                return true;
            }
        }

        @Fallback
        static boolean doOther(VirtualFrame virtualFrame,
                        LocalAccessor yieldedValue,
                        LocalAccessor returnedValue,
                        Object obj,
                        Object arg,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Bind("$bytecodeIndex") int bci,
                        @Cached PyObjectCallMethodObjArgs callMethodNode,
                        @Exclusive @Cached IsBuiltinObjectProfile stopIterationProfile,
                        @Exclusive @Cached PyGenFetchStopIterationValue getValue) {
            try {
                Object value = callMethodNode.execute(virtualFrame, inliningTarget, obj, T_SEND, arg);
                yieldedValue.setObject(bytecode, virtualFrame, value);
                return false;
            } catch (PException e) {
                handleException(virtualFrame, e, inliningTarget, bytecode, stopIterationProfile, getValue, returnedValue);
                return true;
            }
        }

        private static void handleException(VirtualFrame frame, PException e, Node inliningTarget, BytecodeNode bytecode,
                        IsBuiltinObjectProfile stopIterationProfile,
                        PyGenFetchStopIterationValue getValue,
                        LocalAccessor returnedValue) {
            e.expectStopIteration(inliningTarget, stopIterationProfile);
            returnedValue.setObject(bytecode, frame, getValue.execute(inliningTarget, (PBaseException) e.getUnreifiedException()));
        }

    }

    /**
     * used in the implementation of {@code yield from}
     */
    @Operation(storeBytecodeIndex = true)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class YieldFromThrow {

        private static final TruffleString T_CLOSE = tsLiteral("close");
        private static final TruffleString T_THROW = tsLiteral("throw");

        @Specialization(excludeForUncached = true)
        static boolean doGenerator(VirtualFrame frame,
                        LocalAccessor yieldedValue,
                        LocalAccessor returnedValue,
                        PGenerator generator,
                        PException exception,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached CommonGeneratorBuiltins.ThrowNode throwNode,
                        @Cached CommonGeneratorBuiltins.CloseNode closeNode,
                        @Exclusive @Cached IsBuiltinObjectProfile profileExit,
                        @Exclusive @Cached IsBuiltinObjectProfile stopIterationProfile,
                        @Exclusive @Cached PyGenFetchStopIterationValue getValue) {
            if (profileExit.profileException(inliningTarget, exception, GeneratorExit)) {
                closeNode.execute(frame, generator);
                throw exception;
            } else {
                try {
                    Object value = throwNode.execute(frame, generator, exception.getEscapedException(), PNone.NO_VALUE, PNone.NO_VALUE);
                    yieldedValue.setObject(bytecode, frame, value);
                    return false;
                } catch (PException e) {
                    handleException(frame, e, inliningTarget, bytecode, stopIterationProfile, getValue, returnedValue);
                    return true;
                }
            }
        }

        @Fallback
        static boolean doOther(VirtualFrame frame,
                        LocalAccessor yieldedValue,
                        LocalAccessor returnedValue,
                        Object obj,
                        Object exception,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Cached PyObjectLookupAttr lookupThrow,
                        @Cached PyObjectLookupAttr lookupClose,
                        @Cached CallNode callThrow,
                        @Cached CallNode callClose,
                        @Cached WriteUnraisableNode writeUnraisableNode,
                        @Exclusive @Cached IsBuiltinObjectProfile profileExit,
                        @Exclusive @Cached IsBuiltinObjectProfile stopIterationProfile,
                        @Exclusive @Cached PyGenFetchStopIterationValue getValue) {
            PException pException = (PException) exception;
            if (profileExit.profileException(inliningTarget, pException, GeneratorExit)) {
                Object close = PNone.NO_VALUE;
                try {
                    close = lookupClose.execute(frame, inliningTarget, obj, T_CLOSE);
                } catch (PException e) {
                    writeUnraisableNode.execute(frame, e.getEscapedException(), null, obj);
                }
                if (close != PNone.NO_VALUE) {
                    callClose.execute(frame, close);
                }
                throw pException;
            } else {
                Object throwMethod = lookupThrow.execute(frame, inliningTarget, obj, T_THROW);
                if (throwMethod == PNone.NO_VALUE) {
                    throw pException;
                }
                try {
                    Object value = callThrow.execute(frame, throwMethod, pException.getEscapedException());
                    yieldedValue.setObject(bytecode, frame, value);
                    return false;
                } catch (PException e) {
                    handleException(frame, e, inliningTarget, bytecode, stopIterationProfile, getValue, returnedValue);
                    return true;
                }
            }
        }

        private static void handleException(VirtualFrame frame, PException e, Node inliningTarget, BytecodeNode bytecode,
                        IsBuiltinObjectProfile stopIterationProfile, PyGenFetchStopIterationValue getValue,
                        LocalAccessor returnedValue) {
            e.expectStopIteration(inliningTarget, stopIterationProfile);
            returnedValue.setObject(bytecode, frame, getValue.execute(inliningTarget, (PBaseException) e.getUnreifiedException()));
        }
    }

    /**
     * Wraps the value {@link PAsyncGenWrappedValue}. CPython 3.11 opcode, used here to avoid a
     * runtime check.
     */
    @Operation(storeBytecodeIndex = false)
    public static final class AsyncGenWrap {
        @Specialization
        static Object doIt(Object value,
                        @Bind PythonLanguage language) {
            return new PAsyncGenWrappedValue(language, value);
        }
    }

    /**
     * If given exception is {@link PythonBuiltinClassType#StopAsyncIteration} do nothing, otherwise
     * rethrow the exception. Used to implement the termination condition of {@code async for}.
     */
    @Operation(storeBytecodeIndex = false)
    @ImportStatic(PGuards.class)
    public static final class ExpectStopAsyncIteration {
        @Specialization
        static void doNone(PNone none) {
        }

        @Specialization
        static void doPException(VirtualFrame frame, PException exception,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecodeNode,
                        @Bind("$bytecodeIndex") int bci,
                        @Cached InlinedBranchProfile foreignExceptionProfile,
                        @Cached IsBuiltinObjectProfile isStopAsyncIteration) {
            // An exception constructor can return a foreign exception. Looking up its Python
            // class below may call into the foreign language.
            if (exception.getUnreifiedException() instanceof AbstractTruffleException) {
                foreignExceptionProfile.enter(inliningTarget);
                bytecodeNode.setBytecodeIndex(frame, bci);
            }
            if (!isStopAsyncIteration.profileException(inliningTarget, exception, PythonBuiltinClassType.StopAsyncIteration)) {
                reraiseException(exception, bytecodeNode);
            }
        }

        @InliningCutoff
        private static void reraiseException(PException exception, BytecodeNode bytecodeNode) {
            throw exception.getExceptionForReraise(bytecodeNode, !((PBytecodeDSLRootNode) bytecodeNode.getRootNode()).internal);
        }

        @Specialization(guards = "!isPException(exception)")
        static void doInteropException(AbstractTruffleException exception) {
            throw exception;
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class LoadAndClearTempLocal {
        @Specialization
        public static Object doObject(VirtualFrame frame, LocalAccessor accessor,
                        @Bind BytecodeNode bytecodeNode) {
            Object result = accessor.getObject(bytecodeNode, frame);
            accessor.clear(bytecodeNode, frame);
            return result;
        }
    }

    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = int.class)
    public static final class DeleteLocal {

        @Specialization(guards = "!accessor.isCleared(bytecodeNode, frame)")
        public static void doObject(VirtualFrame frame, LocalAccessor accessor, int index,
                        @Bind BytecodeNode bytecodeNode) {
            accessor.clear(bytecodeNode, frame);
        }

        @Fallback
        public static void doFallback(VirtualFrame frame, LocalAccessor accessor, int index,
                        @Bind BytecodeNode bytecodeNode) {
            throw raiseUnbound(bytecodeNode, index);
        }
    }

    @TruffleBoundary
    private static PException raiseUnbound(BytecodeNode bytecodeNode, int index) {
        TruffleString localName = ((PBytecodeDSLRootNode) bytecodeNode.getRootNode()).getCodeUnit().varnames[index];
        throw PRaiseNode.raiseStatic(bytecodeNode, PythonBuiltinClassType.UnboundLocalError, ErrorMessages.LOCAL_VAR_REFERENCED_BEFORE_ASSIGMENT, localName);
    }

    /**
     * Creates a TypeVar, TypeVarTuple or ParamSpec object. The constant argument determines
     * (defined in {@link MakeTypeParamKind}) which and whether it will need to pop bound or
     * constraints for a TypeVar.
     */
    @Operation(storeBytecodeIndex = false)
    @ConstantOperand(type = int.class)
    public static final class MakeTypeParam {
        @Specialization
        public static Object doObject(int kind, TruffleString name, Object boundOrConstraint,
                        @Bind PBytecodeDSLRootNode rootNode) {
            Object evaluateBound = null;
            Object evaluateConstraints = null;

            if (kind == MakeTypeParamKind.TYPE_VAR_WITH_BOUND) {
                evaluateBound = boundOrConstraint;
            } else if (kind == MakeTypeParamKind.TYPE_VAR_WITH_CONSTRAINTS) {
                evaluateConstraints = boundOrConstraint;
            }

            PythonLanguage language = PythonLanguage.get(rootNode);
            return switch (kind) {
                case MakeTypeParamKind.TYPE_VAR, MakeTypeParamKind.TYPE_VAR_WITH_BOUND,
                                MakeTypeParamKind.TYPE_VAR_WITH_CONSTRAINTS -> PFactory.createTypeVar(language, name,
                                                evaluateBound == null ? PNone.NONE : null, evaluateBound,
                                                evaluateConstraints == null ? PFactory.createEmptyTuple(language) : null, evaluateConstraints,
                                                false, false, true);
                case MakeTypeParamKind.PARAM_SPEC ->
                    PFactory.createParamSpec(language, name, PNone.NONE, false, false, true);
                case MakeTypeParamKind.TYPE_VAR_TUPLE -> PFactory.createTypeVarTuple(language, name);
                default -> throw shouldNotReachHere();
            };
        }
    }

    /**
     * Creates a TypeAliasType object. Arguments: name, type parameters (tuple or null), and the
     * value of the type alias.
     */
    @Operation(storeBytecodeIndex = false)
    public static final class MakeTypeAliasType {
        @Specialization
        public static PTypeAliasType doObject(TruffleString name, Object typeParams, Object computeValue,
                        @Bind BytecodeNode bytecodeNode) {
            PythonLanguage language = PythonLanguage.get(bytecodeNode);
            // bytecode compiler should ensure that typeParams are either PTuple or null
            return PFactory.createTypeAliasType(language, name, (PTuple) typeParams, computeValue, null, null);
        }
    }

    /**
     * Creates a base for generic classes by calling typing._GenericAlias. Expects Python tuple as
     * an argument.
     */
    @Operation(storeBytecodeIndex = true)
    public static final class MakeGeneric {
        @Specialization
        static Object makeGeneric(VirtualFrame frame, PTuple params,
                        @Bind Node inliningTarget,
                        @Cached UnpackTypeVarTuplesNode unpackTypeVarTuplesNode,
                        @Cached CallTypingFuncObjectNode callTypingFuncObjectNode) {
            params = unpackTypeVarTuplesNode.execute(frame, inliningTarget, params);
            return callTypingFuncObjectNode.execute(frame, inliningTarget, T_GENERIC_ALIAS, PythonBuiltinClassType.PGeneric, params);
        }
    }

    /**
     * Returns false if the provided argument is PNone, else returns true.
     */
    @Operation(storeBytecodeIndex = false)
    public static final class IsNotNone {
        @Specialization
        static boolean doNone(PNone none) {
            return false;
        }

        @Fallback
        static boolean doOther(Object o,
                        @Bind Node inliningTarget,
                        @Cached IsForeignObjectNode isForeignObjectNode,
                        @Cached LazyInteropLibrary lib) {
            return !(isForeignObjectNode.execute(inliningTarget, o) && lib.get(inliningTarget).isNull(o));
        }
    }

    /**
     * Returns true if the provided argument is PNone, else returns false.
     */
    @Operation(storeBytecodeIndex = false)
    public static final class IsNone {
        @Specialization
        static boolean doNone(PNone none) {
            return true;
        }

        @Fallback
        static boolean doOther(Object o,
                        @Bind Node inliningTarget,
                        @Cached IsForeignObjectNode isForeignObjectNode,
                        @Cached LazyInteropLibrary lib) {
            return isForeignObjectNode.execute(inliningTarget, o) && lib.get(inliningTarget).isNull(o);
        }
    }

    /**
     * Returns true, if the exception is reraise of the matched exception group or it was raised
     * excplicitly. Returns false for new exceptions.
     */
    @Operation(storeBytecodeIndex = false)
    public static final class IsExceptionGroup {
        @Specialization
        static boolean checkException(VirtualFrame frame, PException exception, PException exceptionOrig) {
            if (exception.getUnreifiedException() instanceof PBaseExceptionGroup exceptionGroup) {
                PException parent = exceptionGroup.getParent();
                if (parent == exceptionOrig) {
                    // this is an explicit raise of a matched exceptions group.
                    return true;
                } else if (exceptionGroup == exceptionOrig.getUnreifiedException()) {
                    // reraise
                    return true;
                }
            }
            // new exception; no rethrow or reraise
            return false;
        }

        @Specialization
        static boolean checkExceptionGroup(VirtualFrame frame, PBaseExceptionGroup exceptionGroup, PException exceptionOrig) {
            PException parent = exceptionGroup.getParent();
            if (parent == exceptionOrig) {
                // this is a rethrow of a matched exceptions group.
                return true;
            } else if (exceptionGroup == exceptionOrig.getUnreifiedException()) {
                // reraise
                return true;
            }
            return false;
        }

        @Fallback
        static boolean checkOther(VirtualFrame frame, Object object, Object excOrig) {
            return false;
        }
    }

    @Operation(storeBytecodeIndex = false)
    public static final class GetCaughtException {
        @Specialization
        static Object execute(VirtualFrame frame,
                        @Cached ExceptionStateNodes.GetCaughtExceptionNode getCaughtExceptionNode) {
            Object exception = getCaughtExceptionNode.execute(frame);
            return exception;
        }
    }

    @ImportStatic(PGuards.class)
    @Operation(storeBytecodeIndex = false, forceCached = true)
    @GenerateInline(false)
    @ConstantOperand(type = LocalAccessor.class)
    @ConstantOperand(type = LocalAccessor.class)
    public static final class SplitExceptionGroups {
        @TruffleBoundary
        private static void raiseIfNoExceptionTuples(Node inliningTarget, Object clause, ValidExceptionNode isValidException, IsSubtypeNode isSubtypeNode,
                        SequenceStorageNodes.GetItemScalarNode getItemNode) {
            if (PyTupleCheckNode.executeUncached(clause)) {
                PTuple clauseTuple = ConstructTupleNode.getUncached().execute(null, clause);
                SequenceStorage storage = clauseTuple.getSequenceStorage();
                int length = storage.length();
                for (int i = 0; i < length; i++) {
                    Object clauseType = getItemNode.execute(inliningTarget, storage, i);
                    raiseIfNoException(inliningTarget, clauseType, isValidException, isSubtypeNode, getItemNode);
                }
            }
        }

        @TruffleBoundary
        private static void raiseIfNoException(Node inliningTarget, Object clause, ValidExceptionNode isValidException, IsSubtypeNode isSubtypeNode,
                        SequenceStorageNodes.GetItemScalarNode getItemNode) {
            if (PyTupleCheckNode.executeUncached(clause)) {
                raiseIfNoExceptionTuples(inliningTarget, clause, isValidException, isSubtypeNode, getItemNode);
            } else {
                if (!isValidException.execute(clause)) {
                    throw PRaiseNode.raiseStatic(inliningTarget, TypeError, ErrorMessages.CATCHING_CLS_NOT_ALLOWED);
                } else if (isSubtypeNode.execute(clause, PythonBuiltinClassType.PBaseExceptionGroup)) {
                    throw PRaiseNode.raiseStatic(inliningTarget, TypeError, ErrorMessages.NO_EXCEPTION_GROUPS_IN_EXCEPT_STAR);
                }
            }
        }

        public static final TruffleString T_SPLIT = tsLiteral("split");

        @Specialization(guards = "isNone(e)")
        public static boolean matchObject(VirtualFrame frame,
                        LocalAccessor matchedGroup, LocalAccessor unmatchedGroup,
                        PNone e, Object clause, Object exceptionOrig,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode) {
            matchedGroup.setObject(bytecode, frame, PNone.NONE);
            unmatchedGroup.setObject(bytecode, frame, PNone.NONE);
            return false;
        }

        @StoreBytecodeIndex
        @Specialization(guards = "containsPBaseExceptionGroup(exceptionGroup)")
        public static boolean makePythonGroup(VirtualFrame frame,
                        LocalAccessor matchedGroup, LocalAccessor unmatchedGroup,
                        PException exceptionGroup, Object clause, PException exceptionOrig,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Shared @Cached ValidExceptionNode isValidException,
                        @Shared @Cached IsSubtypeNode isSubtypeNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Shared @Cached BaseExceptionGroupBuiltins.BaseExceptionGroupNode exceptionGroupNode,
                        @Cached InlinedConditionProfile isExceptionGroup,
                        @Cached PyObjectCallMethodObjArgs callSplit,
                        @Cached InlinedConditionProfile pExceptionGroupProfileMatched,
                        @Cached InlinedConditionProfile pExceptionGroupProfileUnmatched) {
            raiseIfNoException(inliningTarget, clause, isValidException, isSubtypeNode, getItemNode);

            if (exceptionGroup.getUnreifiedException() instanceof PBaseExceptionGroup group) {
                PythonLanguage language = PythonLanguage.get(inliningTarget);
                PTuple rv = (PTuple) callSplit.execute(frame, inliningTarget, group, T_SPLIT, clause);

                Object matched = getItemNode.execute(inliningTarget, rv.getSequenceStorage(), 0);
                Object unmatched = getItemNode.execute(inliningTarget, rv.getSequenceStorage(), 1);

                matchedGroup.setObject(bytecode, frame, matched);
                unmatchedGroup.setObject(bytecode, frame, unmatched);

                boolean didSomethingMatch = false;
                if (pExceptionGroupProfileMatched.profile(inliningTarget, matched instanceof PBaseExceptionGroup)) {
                    didSomethingMatch = true;

                    PBaseExceptionGroup matchedCast = (PBaseExceptionGroup) matched;
                    if (group.getParent() != null) {
                        matchedCast.setParent(group.getParent());
                    } else {
                        matchedCast.setParent(exceptionGroup);
                    }
                    matchedCast.setContextExplicitly(group.getContext());
                    PException matchedException = PException.fromExceptionInfo(matched, PythonOptions.isPExceptionWithJavaStacktrace(language));
                    matchedGroup.setObject(bytecode, frame, matchedException);
                } else {
                    matchedGroup.setObject(bytecode, frame, PNone.NONE);
                }

                if (pExceptionGroupProfileUnmatched.profile(inliningTarget, unmatched instanceof PBaseExceptionGroup)) {
                    PBaseExceptionGroup unmatchedCast = (PBaseExceptionGroup) unmatched;
                    if (group.getParent() != null) {
                        unmatchedCast.setParent(group.getParent());
                    } else {
                        unmatchedCast.setParent(exceptionGroup);
                    }
                    unmatchedCast.setContextExplicitly(group.getContext());
                    PException unmatchedException = PException.fromExceptionInfo(unmatched, PythonOptions.isPExceptionWithJavaStacktrace(language));
                    unmatchedGroup.setObject(bytecode, frame, unmatchedException);
                } else {
                    unmatchedGroup.setObject(bytecode, frame, PNone.NONE);
                }

                return didSomethingMatch;
            }

            return false;
        }

        @StoreBytecodeIndex
        @Specialization(guards = "!containsPBaseExceptionGroup(exception)")
        public static boolean makePythonSingle(VirtualFrame frame,
                        LocalAccessor matchedGroup, LocalAccessor unmatchedGroup,
                        PException exception, Object clause, PException exceptionOrig,
                        @Bind Node inliningTarget,
                        @Bind BytecodeNode bytecode,
                        @Shared @Cached ValidExceptionNode isValidException,
                        @Shared @Cached IsSubtypeNode isSubtypeNode,
                        @Cached ExceptMatchNode exceptMatchNode,
                        @Exclusive @Cached SequenceStorageNodes.GetItemScalarNode getItemNode,
                        @Shared @Cached BaseExceptionGroupBuiltins.BaseExceptionGroupNode exceptionGroupNode,
                        @Cached PyObjectGetAttr getAttr) {
            raiseIfNoException(inliningTarget, clause, isValidException, isSubtypeNode, getItemNode);
            if (exceptMatchNode.executeMatch(exception, clause)) {
                PythonLanguage language = PythonLanguage.get(inliningTarget);
                PBaseExceptionGroup group = exceptionGroupNode.execute(frame,
                                getAttr.execute(inliningTarget, PythonContext.get(inliningTarget).getBuiltins(), T_EXCEPTION_GROUP),
                                StringLiterals.T_EMPTY_STRING,
                                PFactory.createList(PythonLanguage.get(inliningTarget), new Object[]{exception.getUnreifiedException()}));
                group.setParent(exceptionOrig);
                matchedGroup.setObject(bytecode, frame, PException.fromExceptionInfo(group, PythonOptions.isPExceptionWithJavaStacktrace(language)));
                unmatchedGroup.setObject(bytecode, frame, PNone.NONE);
                return true;
            }
            return false;
        }
    }

    public static final class FastPathBailoutException extends SlowPathException {
        private static final long serialVersionUID = 8275772171120097556L;
        private static final FastPathBailoutException INSTANCE = new FastPathBailoutException();

        private FastPathBailoutException() {
        }
    }
}
