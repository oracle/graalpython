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
package com.oracle.graal.python.builtins;

import static com.oracle.graal.python.nodes.BuiltinNames.J_BUILTINS;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DEFAULTDICT;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DEQUE;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DEQUE_ITER;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DEQUE_REV_ITER;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_ITEMITERATOR;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_ITEMS;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_KEYITERATOR;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_KEYS;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_REVERSE_ITEMITERATOR;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_REVERSE_KEYITERATOR;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_REVERSE_VALUEITERATOR;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_VALUEITERATOR;
import static com.oracle.graal.python.nodes.BuiltinNames.J_DICT_VALUES;
import static com.oracle.graal.python.nodes.BuiltinNames.J_GENERIC;
import static com.oracle.graal.python.nodes.BuiltinNames.J_LRU_CACHE_WRAPPER;
import static com.oracle.graal.python.nodes.BuiltinNames.J_MD5;
import static com.oracle.graal.python.nodes.BuiltinNames.J_MEMBER_DESCRIPTOR;
import static com.oracle.graal.python.nodes.BuiltinNames.J_NO_DEFAULT_TYPE;
import static com.oracle.graal.python.nodes.BuiltinNames.J_ORDERED_DICT;
import static com.oracle.graal.python.nodes.BuiltinNames.J_PARAM_SPEC;
import static com.oracle.graal.python.nodes.BuiltinNames.J_PARAM_SPEC_ARGS;
import static com.oracle.graal.python.nodes.BuiltinNames.J_PARAM_SPEC_KWARGS;
import static com.oracle.graal.python.nodes.BuiltinNames.J_PARTIAL;
import static com.oracle.graal.python.nodes.BuiltinNames.J_POLYGLOT;
import static com.oracle.graal.python.nodes.BuiltinNames.J_POSIX;
import static com.oracle.graal.python.nodes.BuiltinNames.J_PROPERTY;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SHA1;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SHA2;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SHA3;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SIGNAL;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SIMPLE_QUEUE;
import static com.oracle.graal.python.nodes.BuiltinNames.J_TUPLE_GETTER;
import static com.oracle.graal.python.nodes.BuiltinNames.J_TYPES;
import static com.oracle.graal.python.nodes.BuiltinNames.J_TYPE_ALIAS_TYPE;
import static com.oracle.graal.python.nodes.BuiltinNames.J_TYPE_VAR;
import static com.oracle.graal.python.nodes.BuiltinNames.J_TYPE_VAR_TUPLE;
import static com.oracle.graal.python.nodes.BuiltinNames.J_TYPING;
import static com.oracle.graal.python.nodes.BuiltinNames.J_WRAPPER_DESCRIPTOR;
import static com.oracle.graal.python.nodes.BuiltinNames.J__CONTEXTVARS;
import static com.oracle.graal.python.nodes.BuiltinNames.J__SIGNAL;
import static com.oracle.graal.python.nodes.BuiltinNames.J__SOCKET;
import static com.oracle.graal.python.nodes.BuiltinNames.J__SSL;
import static com.oracle.graal.python.nodes.BuiltinNames.J__STRUCT;
import static com.oracle.graal.python.nodes.BuiltinNames.J__THREAD;
import static com.oracle.graal.python.nodes.BuiltinNames.J__TYPING;
import static com.oracle.graal.python.util.PythonUtils.toInternedTruffleStringUncached;
import static com.oracle.graal.python.util.PythonUtils.toTruffleStringUncached;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.HashNotImplemented;
import com.oracle.graal.python.annotations.Slot;
import com.oracle.graal.python.builtins.modules.StatResultBuiltins;
import com.oracle.graal.python.builtins.modules.ast.AstBuiltins;
import com.oracle.graal.python.builtins.modules.bz2.BZ2CompressorBuiltins;
import com.oracle.graal.python.builtins.modules.bz2.BZ2DecompressorBuiltins;
import com.oracle.graal.python.builtins.modules.cjkcodecs.MultibyteIncrementalDecoderBuiltins;
import com.oracle.graal.python.builtins.modules.cjkcodecs.MultibyteIncrementalEncoderBuiltins;
import com.oracle.graal.python.builtins.modules.cjkcodecs.MultibyteStreamReaderBuiltins;
import com.oracle.graal.python.builtins.modules.cjkcodecs.MultibyteStreamWriterBuiltins;
import com.oracle.graal.python.builtins.modules.csv.CSVDialectBuiltins;
import com.oracle.graal.python.builtins.modules.csv.CSVReaderBuiltins;
import com.oracle.graal.python.builtins.modules.datetime.DateBuiltins;
import com.oracle.graal.python.builtins.modules.datetime.DateTimeBuiltins;
import com.oracle.graal.python.builtins.modules.datetime.TimeBuiltins;
import com.oracle.graal.python.builtins.modules.datetime.TimeDeltaBuiltins;
import com.oracle.graal.python.builtins.modules.datetime.TimeZoneBuiltins;
import com.oracle.graal.python.builtins.modules.datetime.TzInfoBuiltins;
import com.oracle.graal.python.builtins.modules.functools.KeyWrapperBuiltins;
import com.oracle.graal.python.builtins.modules.functools.LruCacheWrapperBuiltins;
import com.oracle.graal.python.builtins.modules.functools.PartialBuiltins;
import com.oracle.graal.python.builtins.modules.hashlib.Blake2bObjectBuiltins;
import com.oracle.graal.python.builtins.modules.hashlib.HashObjectBuiltins;
import com.oracle.graal.python.builtins.modules.hashlib.Sha3Builtins;
import com.oracle.graal.python.builtins.modules.io.BufferedIOMixinBuiltins;
import com.oracle.graal.python.builtins.modules.io.BufferedRWPairBuiltins;
import com.oracle.graal.python.builtins.modules.io.BufferedRandomBuiltins;
import com.oracle.graal.python.builtins.modules.io.BufferedReaderBuiltins;
import com.oracle.graal.python.builtins.modules.io.BufferedReaderMixinBuiltins;
import com.oracle.graal.python.builtins.modules.io.BufferedWriterBuiltins;
import com.oracle.graal.python.builtins.modules.io.BytesIOBuiltins;
import com.oracle.graal.python.builtins.modules.io.FileIOBuiltins;
import com.oracle.graal.python.builtins.modules.io.IOBaseBuiltins;
import com.oracle.graal.python.builtins.modules.io.IncrementalNewlineDecoderBuiltins;
import com.oracle.graal.python.builtins.modules.io.StringIOBuiltins;
import com.oracle.graal.python.builtins.modules.io.TextIOWrapperBuiltins;
import com.oracle.graal.python.builtins.modules.io.WindowsConsoleIOBuiltins;
import com.oracle.graal.python.builtins.modules.json.JSONEncoderBuiltins;
import com.oracle.graal.python.builtins.modules.json.JSONScannerBuiltins;
import com.oracle.graal.python.builtins.modules.lsprof.ProfilerBuiltins;
import com.oracle.graal.python.builtins.modules.lzma.LZMACompressorBuiltins;
import com.oracle.graal.python.builtins.modules.lzma.LZMADecompressorBuiltins;
import com.oracle.graal.python.builtins.modules.multiprocessing.SemLockBuiltins;
import com.oracle.graal.python.builtins.modules.pickle.PickleBufferBuiltins;
import com.oracle.graal.python.builtins.modules.pickle.PicklerBuiltins;
import com.oracle.graal.python.builtins.modules.pickle.PicklerMemoProxyBuiltins;
import com.oracle.graal.python.builtins.modules.pickle.UnpicklerBuiltins;
import com.oracle.graal.python.builtins.modules.pickle.UnpicklerMemoProxyBuiltins;
import com.oracle.graal.python.builtins.modules.pyexpat.XMLParserBuiltins;
import com.oracle.graal.python.builtins.modules.re.MatchBuiltins;
import com.oracle.graal.python.builtins.modules.re.PatternBuiltins;
import com.oracle.graal.python.builtins.modules.weakref.ProxyTypeBuiltins;
import com.oracle.graal.python.builtins.modules.zlib.ZlibDecompressorBuiltins;
import com.oracle.graal.python.builtins.objects.NoneBuiltins;
import com.oracle.graal.python.builtins.objects.NotImplementedBuiltins;
import com.oracle.graal.python.builtins.objects.array.ArrayBuiltins;
import com.oracle.graal.python.builtins.objects.asyncio.ANextAwaitableBuiltins;
import com.oracle.graal.python.builtins.objects.asyncio.AsyncGenSendBuiltins;
import com.oracle.graal.python.builtins.objects.asyncio.AsyncGenThrowBuiltins;
import com.oracle.graal.python.builtins.objects.asyncio.AsyncGeneratorBuiltins;
import com.oracle.graal.python.builtins.objects.asyncio.CoroutineWrapperBuiltins;
import com.oracle.graal.python.builtins.objects.bool.BoolBuiltins;
import com.oracle.graal.python.builtins.objects.bytes.ByteArrayBuiltins;
import com.oracle.graal.python.builtins.objects.bytes.BytesBuiltins;
import com.oracle.graal.python.builtins.objects.bytes.BytesCommonBuiltins;
import com.oracle.graal.python.builtins.objects.cell.CellBuiltins;
import com.oracle.graal.python.builtins.objects.code.CodeBuiltins;
import com.oracle.graal.python.builtins.objects.complex.ComplexBuiltins;
import com.oracle.graal.python.builtins.objects.contextvars.ContextBuiltins;
import com.oracle.graal.python.builtins.objects.contextvars.ContextIteratorBuiltins;
import com.oracle.graal.python.builtins.objects.contextvars.ContextVarBuiltins;
import com.oracle.graal.python.builtins.objects.contextvars.TokenBuiltins;
import com.oracle.graal.python.builtins.objects.decimal.DecimalBuiltins;
import com.oracle.graal.python.builtins.objects.decimal.DecimalContextBuiltins;
import com.oracle.graal.python.builtins.objects.decimal.DecimalSignalDictBuiltins;
import com.oracle.graal.python.builtins.objects.deque.DequeBuiltins;
import com.oracle.graal.python.builtins.objects.deque.DequeIterBuiltins;
import com.oracle.graal.python.builtins.objects.deque.DequeIterCommonBuiltins;
import com.oracle.graal.python.builtins.objects.deque.DequeRevIterBuiltins;
import com.oracle.graal.python.builtins.objects.dict.DefaultDictBuiltins;
import com.oracle.graal.python.builtins.objects.dict.DictBuiltins;
import com.oracle.graal.python.builtins.objects.dict.DictReprBuiltin;
import com.oracle.graal.python.builtins.objects.dict.DictValuesBuiltins;
import com.oracle.graal.python.builtins.objects.dict.DictViewBuiltins;
import com.oracle.graal.python.builtins.objects.ellipsis.EllipsisBuiltins;
import com.oracle.graal.python.builtins.objects.enumerate.EnumerateBuiltins;
import com.oracle.graal.python.builtins.objects.exception.AttributeErrorBuiltins;
import com.oracle.graal.python.builtins.objects.exception.BaseExceptionBuiltins;
import com.oracle.graal.python.builtins.objects.exception.BaseExceptionGroupBuiltins;
import com.oracle.graal.python.builtins.objects.exception.ImportErrorBuiltins;
import com.oracle.graal.python.builtins.objects.exception.KeyErrorBuiltins;
import com.oracle.graal.python.builtins.objects.exception.NameErrorBuiltins;
import com.oracle.graal.python.builtins.objects.exception.OsErrorBuiltins;
import com.oracle.graal.python.builtins.objects.exception.StopIterationBuiltins;
import com.oracle.graal.python.builtins.objects.exception.SyntaxErrorBuiltins;
import com.oracle.graal.python.builtins.objects.exception.SystemExitBuiltins;
import com.oracle.graal.python.builtins.objects.exception.UnicodeDecodeErrorBuiltins;
import com.oracle.graal.python.builtins.objects.exception.UnicodeEncodeErrorBuiltins;
import com.oracle.graal.python.builtins.objects.exception.UnicodeTranslateErrorBuiltins;
import com.oracle.graal.python.builtins.objects.filter.FilterBuiltins;
import com.oracle.graal.python.builtins.objects.floats.FloatBuiltins;
import com.oracle.graal.python.builtins.objects.foreign.ForeignAbstractClassBuiltins;
import com.oracle.graal.python.builtins.objects.foreign.ForeignBooleanBuiltins;
import com.oracle.graal.python.builtins.objects.foreign.ForeignExecutableBuiltins;
import com.oracle.graal.python.builtins.objects.foreign.ForeignInstantiableBuiltins;
import com.oracle.graal.python.builtins.objects.foreign.ForeignIterableBuiltins;
import com.oracle.graal.python.builtins.objects.foreign.ForeignNumberBuiltins;
import com.oracle.graal.python.builtins.objects.foreign.ForeignObjectBuiltins;
import com.oracle.graal.python.builtins.objects.foreign.ForeignTimeZoneBuiltins;
import com.oracle.graal.python.builtins.objects.frame.FrameBuiltins;
import com.oracle.graal.python.builtins.objects.frame.FrameLocalsProxyBuiltins;
import com.oracle.graal.python.builtins.objects.function.AbstractFunctionBuiltins;
import com.oracle.graal.python.builtins.objects.function.FunctionBuiltins;
import com.oracle.graal.python.builtins.objects.function.MethodDescriptorBuiltins;
import com.oracle.graal.python.builtins.objects.function.WrapperDescriptorBuiltins;
import com.oracle.graal.python.builtins.objects.generator.CoroutineBuiltins;
import com.oracle.graal.python.builtins.objects.generator.GeneratorBuiltins;
import com.oracle.graal.python.builtins.objects.getsetdescriptor.GetSetDescriptorTypeBuiltins;
import com.oracle.graal.python.builtins.objects.getsetdescriptor.MemberDescriptorBuiltins;
import com.oracle.graal.python.builtins.objects.ints.IntBuiltins;
import com.oracle.graal.python.builtins.objects.iterator.IteratorBuiltins;
import com.oracle.graal.python.builtins.objects.iterator.SentinelIteratorBuiltins;
import com.oracle.graal.python.builtins.objects.iterator.ZipBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.AccumulateBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.BatchedBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.ChainBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.CombinationsBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.CombinationsWithReplacementBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.CompressBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.CountBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.CycleBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.DropwhileBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.FilterfalseBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.GroupByBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.GrouperBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.IsliceBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.PairwiseBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.PermutationsBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.ProductBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.RepeatBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.StarmapBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.TakewhileBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.TeeBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.TeeDataObjectBuiltins;
import com.oracle.graal.python.builtins.objects.itertools.ZipLongestBuiltins;
import com.oracle.graal.python.builtins.objects.list.ListBuiltins;
import com.oracle.graal.python.builtins.objects.map.MapBuiltins;
import com.oracle.graal.python.builtins.objects.mappingproxy.MappingproxyBuiltins;
import com.oracle.graal.python.builtins.objects.memoryview.MemoryViewBuiltins;
import com.oracle.graal.python.builtins.objects.memoryview.MemoryViewIteratorBuiltins;
import com.oracle.graal.python.builtins.objects.method.AbstractMethodBuiltins;
import com.oracle.graal.python.builtins.objects.method.BuiltinClassmethodBuiltins;
import com.oracle.graal.python.builtins.objects.method.BuiltinFunctionOrMethodBuiltins;
import com.oracle.graal.python.builtins.objects.method.ClassmethodBuiltins;
import com.oracle.graal.python.builtins.objects.method.InstancemethodBuiltins;
import com.oracle.graal.python.builtins.objects.method.MethodBuiltins;
import com.oracle.graal.python.builtins.objects.method.MethodWrapperBuiltins;
import com.oracle.graal.python.builtins.objects.method.StaticmethodBuiltins;
import com.oracle.graal.python.builtins.objects.mmap.MMapBuiltins;
import com.oracle.graal.python.builtins.objects.module.ModuleBuiltins;
import com.oracle.graal.python.builtins.objects.namespace.SimpleNamespaceBuiltins;
import com.oracle.graal.python.builtins.objects.object.ObjectBuiltins;
import com.oracle.graal.python.builtins.objects.ordereddict.OrderedDictBuiltins;
import com.oracle.graal.python.builtins.objects.ordereddict.OrderedDictItemsBuiltins;
import com.oracle.graal.python.builtins.objects.ordereddict.OrderedDictIteratorBuiltins;
import com.oracle.graal.python.builtins.objects.ordereddict.OrderedDictKeysBuiltins;
import com.oracle.graal.python.builtins.objects.ordereddict.OrderedDictValuesBuiltins;
import com.oracle.graal.python.builtins.objects.posix.DirEntryBuiltins;
import com.oracle.graal.python.builtins.objects.posix.ScandirIteratorBuiltins;
import com.oracle.graal.python.builtins.objects.property.PropertyBuiltins;
import com.oracle.graal.python.builtins.objects.queue.SimpleQueueBuiltins;
import com.oracle.graal.python.builtins.objects.random.RandomBuiltins;
import com.oracle.graal.python.builtins.objects.range.RangeBuiltins;
import com.oracle.graal.python.builtins.objects.referencetype.ReferenceTypeBuiltins;
import com.oracle.graal.python.builtins.objects.reversed.ReversedBuiltins;
import com.oracle.graal.python.builtins.objects.set.BaseSetBuiltins;
import com.oracle.graal.python.builtins.objects.set.FrozenSetBuiltins;
import com.oracle.graal.python.builtins.objects.set.SetBuiltins;
import com.oracle.graal.python.builtins.objects.slice.SliceBuiltins;
import com.oracle.graal.python.builtins.objects.socket.SocketBuiltins;
import com.oracle.graal.python.builtins.objects.ssl.MemoryBIOBuiltins;
import com.oracle.graal.python.builtins.objects.ssl.SSLCertificateBuiltins;
import com.oracle.graal.python.builtins.objects.ssl.SSLContextBuiltins;
import com.oracle.graal.python.builtins.objects.ssl.SSLErrorBuiltins;
import com.oracle.graal.python.builtins.objects.str.StringBuiltins;
import com.oracle.graal.python.builtins.objects.struct.StructBuiltins;
import com.oracle.graal.python.builtins.objects.struct.StructUnpackIteratorBuiltins;
import com.oracle.graal.python.builtins.objects.superobject.SuperBuiltins;
import com.oracle.graal.python.builtins.objects.thread.CommonLockBuiltins;
import com.oracle.graal.python.builtins.objects.thread.LockTypeBuiltins;
import com.oracle.graal.python.builtins.objects.thread.RLockBuiltins;
import com.oracle.graal.python.builtins.objects.thread.ThreadHandleBuiltins;
import com.oracle.graal.python.builtins.objects.thread.ThreadLocalBuiltins;
import com.oracle.graal.python.builtins.objects.tokenize.TokenizerIterBuiltins;
import com.oracle.graal.python.builtins.objects.traceback.TracebackBuiltins;
import com.oracle.graal.python.builtins.objects.tuple.CapsuleBuiltins;
import com.oracle.graal.python.builtins.objects.tuple.InstantiableStructSequenceBuiltins;
import com.oracle.graal.python.builtins.objects.tuple.StructSequenceBuiltins;
import com.oracle.graal.python.builtins.objects.tuple.TupleBuiltins;
import com.oracle.graal.python.builtins.objects.tuple.TupleGetterBuiltins;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.TypeBuiltins;
import com.oracle.graal.python.builtins.objects.type.TypeFlags;
import com.oracle.graal.python.builtins.objects.types.GenericAliasBuiltins;
import com.oracle.graal.python.builtins.objects.types.GenericAliasIteratorBuiltins;
import com.oracle.graal.python.builtins.objects.types.UnionTypeBuiltins;
import com.oracle.graal.python.builtins.objects.typing.NoDefaultBuiltins;
import com.oracle.graal.python.builtins.objects.typing.ParamSpecArgsBuiltins;
import com.oracle.graal.python.builtins.objects.typing.ParamSpecBuiltins;
import com.oracle.graal.python.builtins.objects.typing.ParamSpecKwargsBuiltins;
import com.oracle.graal.python.builtins.objects.typing.TypeAliasTypeBuiltins;
import com.oracle.graal.python.builtins.objects.typing.TypeVarBuiltins;
import com.oracle.graal.python.builtins.objects.typing.TypeVarTupleBuiltins;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives.CompilationFinal;
import com.oracle.truffle.api.TruffleOptions;
import com.oracle.truffle.api.interop.TruffleObject;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.library.Message;
import com.oracle.truffle.api.library.ReflectionLibrary;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.strings.TruffleString;

// InteropLibrary is proxied through ReflectionLibrary
@ExportLibrary(ReflectionLibrary.class)
public enum PythonBuiltinClassType implements TruffleObject {

    PythonObject("object", null, newBuilder().publishInModule(J_BUILTINS).basetype().slots(ObjectBuiltins.SLOTS).doc("""
                    object()
                    --

                    The base class of the class hierarchy.

                    When called, it accepts no arguments and returns a new featureless
                    instance that has no instance attributes and cannot be given any.
                    """)),
    PythonClass(
                    "type",
                    PythonObject,
                    newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().typeSubclass().addDict(264).weakListOffset(368).itemsize(40).itemsAtEnd().slots(TypeBuiltins.SLOTS).doc("""
                                    type(object) -> the object's type
                                    type(name, bases, dict, **kwds) -> a new type""")),
    PArray("array", PythonObject, newBuilder().publishInModule("array").basetype().sequence().weakListOffset(48).slots(ArrayBuiltins.SLOTS)),
    PArrayIterator("arrayiterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PIterator("iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PListIterator("list_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PTupleIterator("tuple_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PBytesIterator("bytes_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PBytearrayIterator("bytearray_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PStrIterator("str_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PStrAsciiIterator("str_ascii_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PSetIterator("set_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PRangeIterator("range_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PLongrangeIterator("longrange_iterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PListReverseIterator("list_reverseiterator", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(ReversedBuiltins.SLOTS)),
    /** See {@link com.oracle.graal.python.builtins.objects.function.PBuiltinFunction} */
    PBuiltinFunction("method_descriptor", PythonObject, newBuilder().haveGC().methodDescriptor().disallowInstantiation().slots(AbstractFunctionBuiltins.SLOTS, MethodDescriptorBuiltins.SLOTS)),
    /** See {@link com.oracle.graal.python.builtins.objects.method.PBuiltinMethod} */
    PBuiltinFunctionOrMethod(
                    "builtin_function_or_method",
                    PythonObject,
                    newBuilder().haveGC().disallowInstantiation().weakListOffset(40).slots(AbstractMethodBuiltins.SLOTS, BuiltinFunctionOrMethodBuiltins.SLOTS)),
    /** See {@link com.oracle.graal.python.builtins.objects.function.PBuiltinFunction} */
    WrapperDescriptor(J_WRAPPER_DESCRIPTOR, PythonObject, newBuilder().haveGC().methodDescriptor().disallowInstantiation().slots(AbstractFunctionBuiltins.SLOTS, WrapperDescriptorBuiltins.SLOTS)),
    /** See {@link com.oracle.graal.python.builtins.objects.method.PBuiltinMethod} */
    MethodWrapper("method-wrapper", PythonObject, newBuilder().haveGC().slots(AbstractMethodBuiltins.SLOTS, MethodWrapperBuiltins.SLOTS)),
    /** See {@link com.oracle.graal.python.builtins.objects.method.PBuiltinMethod} */
    PBuiltinMethod("builtin_method", PBuiltinFunctionOrMethod, newBuilder().haveGC()),
    PBuiltinClassMethod("classmethod_descriptor", PythonObject, newBuilder().slots(BuiltinClassmethodBuiltins.SLOTS)),
    GetSetDescriptor("getset_descriptor", PythonObject, newBuilder().haveGC().disallowInstantiation().slots(GetSetDescriptorTypeBuiltins.SLOTS)),
    MemberDescriptor(J_MEMBER_DESCRIPTOR, PythonObject, newBuilder().haveGC().disallowInstantiation().slots(MemberDescriptorBuiltins.SLOTS)),
    PByteArray(
                    "bytearray",
                    PythonObject,
                    newBuilder().publishInModule(J_BUILTINS).basetype().matchSelf().slots(BytesCommonBuiltins.SLOTS, ByteArrayBuiltins.SLOTS).doc("""
                                    bytearray(iterable_of_ints) -> bytearray
                                    bytearray(string, encoding[, errors]) -> bytearray
                                    bytearray(bytes_or_buffer) -> mutable copy of bytes_or_buffer
                                    bytearray(int) -> bytes array of size given by the parameter initialized with null bytes
                                    bytearray() -> empty bytes array

                                    Construct a mutable bytearray object from:
                                      - an iterable yielding integers in range(256)
                                      - a text string encoded using the specified encoding
                                      - a bytes or a buffer object
                                      - any object implementing the buffer API.
                                      - an integer""")),
    PBytes("bytes", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().matchSelf().bytesSubclass().itemsize(1).slots(BytesCommonBuiltins.SLOTS, BytesBuiltins.SLOTS).doc("""
                    bytes(iterable_of_ints) -> bytes
                    bytes(string, encoding[, errors]) -> bytes
                    bytes(bytes_or_buffer) -> immutable copy of bytes_or_buffer
                    bytes(int) -> bytes object of size given by the parameter initialized with null bytes
                    bytes() -> empty bytes object

                    Construct an immutable array of bytes from:
                      - an iterable yielding integers in range(256)
                      - a text string encoded using the specified encoding
                      - any object implementing the buffer API.
                      - an integer""")),
    PCell("cell", PythonObject, newBuilder().haveGC().slots(CellBuiltins.SLOTS)),
    PSimpleNamespace("SimpleNamespace", PythonObject, newBuilder().publishInModule("types").basetype().haveGC().addDict(16).slots(SimpleNamespaceBuiltins.SLOTS).doc("""
                    A simple attribute-based namespace.

                    SimpleNamespace(mapping_or_iterable=(), /, **kwargs)""")),
    PKeyWrapper("KeyWrapper", PythonObject, newBuilder().moduleName("functools").publishInModule("_functools").disallowInstantiation().slots(KeyWrapperBuiltins.SLOTS)),
    PPartial(J_PARTIAL, PythonObject, newBuilder().moduleName("functools").publishInModule("_functools").basetype().addDict().weakListOffset(48).slots(PartialBuiltins.SLOTS).doc("""
                    partial(func, *args, **keywords) - new function with partial application
                    of the given arguments and keywords.
                    """)),
    PLruListElem("_lru_list_elem", PythonObject, newBuilder().publishInModule("functools").haveGC().disallowInstantiation()),
    PLruCacheWrapper(
                    J_LRU_CACHE_WRAPPER,
                    PythonObject,
                    newBuilder().moduleName("functools").publishInModule("_functools").basetype().haveGC().methodDescriptor().addDict().weakListOffset(144).slots(LruCacheWrapperBuiltins.SLOTS).doc("""
                                    Create a cached callable that wraps another function.

                                    user_function:      the function being cached

                                    maxsize:  0         for no caching
                                              None      for unlimited cache size
                                              n         for a bounded cache

                                    typed:    False     cache f(3) and f(3.0) as identical calls
                                              True      cache f(3) and f(3.0) as distinct calls

                                    cache_info_type:    namedtuple class with the fields:
                                                           hits misses currsize maxsize
                                    """)),
    PDeque(J_DEQUE, PythonObject, newBuilder().publishInModule("_collections").moduleName("collections").basetype().haveGC().weakListOffset(208).slots(DequeBuiltins.SLOTS)),
    PTupleGetter(J_TUPLE_GETTER, PythonObject, newBuilder().publishInModule("_collections").basetype().slots(TupleGetterBuiltins.SLOTS)),
    PDequeIter(J_DEQUE_ITER, PythonObject, newBuilder().publishInModule("_collections").haveGC().slots(DequeIterCommonBuiltins.SLOTS, DequeIterBuiltins.SLOTS)),
    PDequeRevIter(J_DEQUE_REV_ITER, PythonObject, newBuilder().publishInModule("_collections").haveGC().slots(DequeIterCommonBuiltins.SLOTS, DequeRevIterBuiltins.SLOTS)),
    PComplex("complex", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().slots(ComplexBuiltins.SLOTS).doc("""
                    Create a complex number from a real part and an optional imaginary part.

                    This is equivalent to (real + imag*1j) where imag defaults to 0.""")),
    PDict("dict", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().matchSelf().mapping().dictSubclass().slots(DictBuiltins.SLOTS, DictReprBuiltin.SLOTS).doc("""
                    dict() -> new empty dictionary
                    dict(mapping) -> new dictionary initialized from a mapping object's
                        (key, value) pairs
                    dict(iterable) -> new dictionary initialized as if via:
                        d = {}
                        for k, v in iterable:
                            d[k] = v
                    dict(**kwargs) -> new dictionary initialized with the name=value pairs
                        in the keyword argument list.  For example:  dict(one=1, two=2)""")),
    PDefaultDict(J_DEFAULTDICT, PDict, newBuilder().moduleName("collections").publishInModule("_collections").basetype().haveGC().mapping().slots(DefaultDictBuiltins.SLOTS)),
    POrderedDict(J_ORDERED_DICT, PDict, newBuilder().publishInModule("_collections").basetype().haveGC().addDict(96).weakListOffset(104).slots(OrderedDictBuiltins.SLOTS)),
    PDictItemIterator(J_DICT_ITEMITERATOR, PythonObject, newBuilder().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PDictReverseItemIterator(J_DICT_REVERSE_ITEMITERATOR, PythonObject, newBuilder().slots(IteratorBuiltins.SLOTS)),
    PDictItemsView(J_DICT_ITEMS, PythonObject, newBuilder().disallowInstantiation().slots(DictViewBuiltins.SLOTS, DictReprBuiltin.SLOTS)),
    PDictKeyIterator(J_DICT_KEYITERATOR, PythonObject, newBuilder().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PDictReverseKeyIterator(J_DICT_REVERSE_KEYITERATOR, PythonObject, newBuilder().slots(IteratorBuiltins.SLOTS)),
    PDictKeysView(J_DICT_KEYS, PythonObject, newBuilder().disallowInstantiation().slots(DictViewBuiltins.SLOTS, DictReprBuiltin.SLOTS)),
    PDictValueIterator(J_DICT_VALUEITERATOR, PythonObject, newBuilder().disallowInstantiation().slots(IteratorBuiltins.SLOTS)),
    PDictReverseValueIterator(J_DICT_REVERSE_VALUEITERATOR, PythonObject, newBuilder().slots(IteratorBuiltins.SLOTS)),
    PDictValuesView(J_DICT_VALUES, PythonObject, newBuilder().disallowInstantiation().slots(DictValuesBuiltins.SLOTS, DictReprBuiltin.SLOTS)),
    POrderedDictKeys("odict_keys", PDictKeysView, newBuilder().slots(OrderedDictKeysBuiltins.SLOTS)),
    POrderedDictValues("odict_values", PDictValuesView, newBuilder().slots(OrderedDictValuesBuiltins.SLOTS)),
    POrderedDictItems("odict_items", PDictItemsView, newBuilder().slots(OrderedDictItemsBuiltins.SLOTS)),
    POrderedDictIterator("odict_iterator", PythonObject, newBuilder().slots(OrderedDictIteratorBuiltins.SLOTS)),
    PEllipsis("ellipsis", PythonObject, newBuilder().slots(EllipsisBuiltins.SLOTS)),
    PEnumerate("enumerate", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().slots(EnumerateBuiltins.SLOTS).doc("""
                    Return an enumerate object.

                      iterable
                        an object supporting iteration

                    The enumerate object yields pairs containing a count (from start, which
                    defaults to zero) and a value yielded by the iterable argument.

                    enumerate is useful for obtaining an indexed list:
                        (0, seq[0]), (1, seq[1]), (2, seq[2]), ...""")),
    PMap("map", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().slots(MapBuiltins.SLOTS).doc("""
                    map(func, *iterables) --> map object

                    Make an iterator that computes the function using arguments from
                    each of the iterables.  Stops when the shortest iterable is exhausted.""")),
    PFilter("filter", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().slots(FilterBuiltins.SLOTS).doc("""
                    filter(function or None, iterable) --> filter object

                    Return an iterator yielding those items of iterable for which function(item)
                    is true. If function is None, return the items that are true.
                    """)),
    PFloat(
                    "float",
                    PythonObject,
                    newBuilder().publishInModule(J_BUILTINS).basetype().matchSelf().slots(FloatBuiltins.SLOTS).doc("""
                                    Convert a string or number to a floating point number, if possible.""")),
    PFrame("frame", PythonObject, newBuilder().haveGC().disallowInstantiation().itemsize(8).slots(FrameBuiltins.SLOTS)),
    PFrameLocalsProxy("FrameLocalsProxy", PythonObject, newBuilder().disallowInstantiation().slots(FrameLocalsProxyBuiltins.SLOTS)),
    PFrozenSet(
                    "frozenset",
                    PythonObject,
                    newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().matchSelf().weakListOffset(192).slots(BaseSetBuiltins.SLOTS, FrozenSetBuiltins.SLOTS).doc("""
                                    frozenset() -> empty frozenset object
                                    frozenset(iterable) -> frozenset object

                                    Build an immutable unordered collection of unique elements.""")),
    PFunction("function", PythonObject, newBuilder().haveGC().methodDescriptor().addDict().weakListOffset(80).slots(AbstractFunctionBuiltins.SLOTS, FunctionBuiltins.SLOTS)),
    PGenerator("generator", PythonObject, newBuilder().haveGC().disallowInstantiation().itemsize(8).weakListOffset(40).slots(GeneratorBuiltins.SLOTS)),
    PCoroutine("coroutine", PythonObject, newBuilder().itemsize(8).weakListOffset(40).slots(CoroutineBuiltins.SLOTS)),
    PCoroutineWrapper("coroutine_wrapper", PythonObject, newBuilder().slots(CoroutineWrapperBuiltins.SLOTS)),
    PAsyncGenerator("async_generator", PythonObject, newBuilder().haveGC().itemsize(8).weakListOffset(40).slots(AsyncGeneratorBuiltins.SLOTS)),
    PAnextAwaitable("anext_awaitable", PythonObject, newBuilder().slots(ANextAwaitableBuiltins.SLOTS)),
    PInt("int", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().matchSelf().longSubclass().itemsize(4).slots(IntBuiltins.SLOTS).doc("""
                    int([x]) -> integer
                    int(x, base=10) -> integer

                    Convert a number or string to an integer, or return 0 if no arguments
                    are given.  If x is a number, return x.__int__().  For floating point
                    numbers, this truncates towards zero.

                    If x is not a number or if base is given, then x must be a string,
                    bytes, or bytearray instance representing an integer literal in the
                    given base.  The literal can be preceded by '+' or '-' and be surrounded
                    by whitespace.  The base defaults to 10.  Valid bases are 0 and 2-36.
                    Base 0 means to interpret the base from the string as an integer literal.""")),
    Boolean("bool", PInt, newBuilder().publishInModule(J_BUILTINS).matchSelf().itemsize(4).slots(BoolBuiltins.SLOTS).doc("""
                    bool(x) -> bool

                    Returns True when the argument x is true, False otherwise.
                    The builtins True and False are the only two instances of the class bool.
                    The class bool is a subclass of the class int, and cannot be subclassed.""")),
    PList("list", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().matchSelf().sequence().listSubclass().slots(ListBuiltins.SLOTS).doc("""
                    Built-in mutable sequence.

                    If no argument is given, the constructor creates a new empty list.
                    The argument must be an iterable if specified.""")),
    PMappingproxy("mappingproxy", PythonObject, newBuilder().haveGC().mapping().slots(MappingproxyBuiltins.SLOTS)),
    PMemoryView(
                    "memoryview",
                    PythonObject,
                    newBuilder().publishInModule(J_BUILTINS).haveGC().sequence().itemsize(8).weakListOffset(136).slots(MemoryViewBuiltins.SLOTS).doc("""
                                    Create a new memoryview object which references the given object.""")),
    PMemoryViewIterator("memory_iterator", PythonObject, newBuilder().slots(MemoryViewIteratorBuiltins.SLOTS)),
    PAsyncGenASend("async_generator_asend", PythonObject, newBuilder().slots(AsyncGenSendBuiltins.SLOTS)),
    PAsyncGenAThrow("async_generator_athrow", PythonObject, newBuilder().slots(AsyncGenThrowBuiltins.SLOTS)),
    PAsyncGenAWrappedValue("async_generator_wrapped_value", PythonObject, newBuilder()),
    PMethod("method", PythonObject, newBuilder().haveGC().weakListOffset(32).slots(AbstractMethodBuiltins.SLOTS, MethodBuiltins.SLOTS).doc("""
                    Create a bound instance method object.""")),
    PMMap("mmap", PythonObject, newBuilder().publishInModule("mmap").basetype().weakListOffset(72).slots(MMapBuiltins.SLOTS).doc("""
                    Windows: mmap(fileno, length[, tagname[, access[, offset]]])

                    Maps length bytes from the file specified by the file handle fileno.

                    Unix: mmap(fileno, length[, flags[, prot[, access[, offset]]]], *, trackfd=True)

                    Maps length bytes from the file specified by the file descriptor fileno. If length
                    is 0, the maximum length of the map is the current size of the file. If trackfd is
                    false, fileno is not duplicated and size() and resize() are unavailable.

                    To map anonymous memory, pass -1 as fileno.""")),
    PNone("NoneType", PythonObject, newBuilder().slots(NoneBuiltins.SLOTS)),
    PNotImplemented("NotImplementedType", PythonObject, newBuilder().slots(NotImplementedBuiltins.SLOTS)),
    PProperty(J_PROPERTY, PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().slots(PropertyBuiltins.SLOTS).doc("""
                    Property attribute.

                      fget
                        function to be used for getting an attribute value
                      fset
                        function to be used for setting an attribute value
                      fdel
                        function to be used for del'ing an attribute
                      doc
                        docstring

                    Typical use is to define a managed attribute x:

                    class C(object):
                        def getx(self): return self._x
                        def setx(self, value): self._x = value
                        def delx(self): del self._x
                        x = property(getx, setx, delx, "I'm the 'x' property.")

                    Decorators make defining new properties or modifying existing ones easy:

                    class C(object):
                        @property
                        def x(self):
                            "I am the 'x' property."
                            return self._x
                        @x.setter
                        def x(self, value):
                            self._x = value
                        @x.deleter
                        def x(self):
                            del self._x""")),
    PSimpleQueue(
                    J_SIMPLE_QUEUE,
                    PythonObject,
                    newBuilder().publishInModule("_queue").basetype().haveGC().weakListOffset(64).slots(SimpleQueueBuiltins.SLOTS).doc("""
                                    SimpleQueue()
                                    --

                                    Simple, unbounded, reentrant FIFO queue.""")),
    PPoll("poll", PythonObject, newBuilder().moduleName("select").haveGC().disallowInstantiation()),
    PRandom("Random", PythonObject, newBuilder().publishInModule("_random").basetype().slots(RandomBuiltins.SLOTS)),
    PRange("range", PythonObject, newBuilder().publishInModule(J_BUILTINS).sequence().slots(RangeBuiltins.SLOTS).doc("""
                    range(stop) -> range object
                    range(start, stop[, step]) -> range object

                    Return an object that produces a sequence of integers from start (inclusive)
                    to stop (exclusive) by step.  range(i, j) produces i, i+1, i+2, ..., j-1.
                    start defaults to 0, and stop is omitted!  range(4) produces 0, 1, 2, 3.
                    These are exactly the valid indices for a list of 4 elements.
                    When step is given, it specifies the increment (or decrement).""")),
    PReferenceType("ReferenceType", PythonObject, newBuilder().publishInModule("_weakref").basetype().haveGC().slots(ReferenceTypeBuiltins.SLOTS)),
    PProxyType("ProxyType", PythonObject, newBuilder().haveGC().moduleName("weakref").publishInModule("_weakref").slots(ProxyTypeBuiltins.SLOTS)),
    PCallableProxyType("CallableProxyType", PythonObject, newBuilder().haveGC().moduleName("weakref").publishInModule("_weakref")),
    PSentinelIterator("callable_iterator", PythonObject, newBuilder().disallowInstantiation().slots(SentinelIteratorBuiltins.SLOTS)),
    PReverseIterator("reversed", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().slots(ReversedBuiltins.SLOTS).doc("""
                    Return a reverse iterator over the values of the given sequence.""")),
    PSet("set", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().matchSelf().weakListOffset(192).slots(BaseSetBuiltins.SLOTS, SetBuiltins.SLOTS).doc("""
                    set() -> new empty set object
                    set(iterable) -> new set object

                    Build an unordered collection of unique elements.""")),
    PSlice("slice", PythonObject, newBuilder().publishInModule(J_BUILTINS).haveGC().slots(SliceBuiltins.SLOTS).doc("""
                    slice(stop)
                    slice(start, stop[, step])

                    Create a slice object.  This is used for extended slicing (e.g. a[0:10:2]).""")),
    PString("str", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().matchSelf().unicodeSubclass().slots(StringBuiltins.SLOTS).doc("""
                    str(object='') -> str
                    str(bytes_or_buffer[, encoding[, errors]]) -> str

                    Create a new string object from the given object. If encoding or
                    errors is specified, then the object must expose a data buffer
                    that will be decoded using the given encoding and error handler.
                    Otherwise, returns the result of object.__str__() (if defined)
                    or repr(object).
                    encoding defaults to sys.getdefaultencoding().
                    errors defaults to 'strict'.""")),
    PTraceback("traceback", PythonObject, newBuilder().basetype().haveGC().slots(TracebackBuiltins.SLOTS)),
    PTuple("tuple", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().matchSelf().sequence().tupleSubclass().itemsize(8).slots(TupleBuiltins.SLOTS).doc("""
                    Built-in immutable sequence.

                    If no argument is given, the constructor returns an empty tuple.
                    If iterable is specified the tuple is initialized from iterable's items.

                    If the argument is a tuple, the return value is the same object.""")),
    PythonModule("module", PythonObject, newBuilder().basetype().haveGC().addDict(16).weakListOffset(40).slots(ModuleBuiltins.SLOTS).doc("""
                    Create a module object.

                    The name must be a string; the optional doc argument can have any type.""")),
    PythonModuleDef("moduledef", PythonObject, newBuilder()),
    Super("super", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().slots(SuperBuiltins.SLOTS).doc("""
                    super() -> same as super(__class__, <first argument>)
                    super(type) -> unbound super object
                    super(type, obj) -> bound super object; requires isinstance(obj, type)
                    super(type, type2) -> bound super object; requires issubclass(type2, type)
                    Typical use to call a cooperative superclass method:
                    class C(B):
                        def meth(self, arg):
                            super().meth(arg)
                    This works for class methods too:
                    class C(B):
                        @classmethod
                        def cmeth(cls, arg):
                            super().cmeth(arg)""")),
    PCode("code", PythonObject, newBuilder().itemsize(2).weakListOffset(136).slots(CodeBuiltins.SLOTS)),
    PGenericAlias("GenericAlias", PythonObject, newBuilder().publishInModule(J_TYPES).basetype().weakListOffset(40).slots(GenericAliasBuiltins.SLOTS)),
    PGenericAliasIterator("generic_alias_iterator", PythonObject, newBuilder().slots(GenericAliasIteratorBuiltins.SLOTS)),
    PUnionType("UnionType", PythonObject, newBuilder().publishInModule(J_TYPES).slots(UnionTypeBuiltins.SLOTS)),
    PZip(
                    "zip",
                    PythonObject,
                    newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().slots(ZipBuiltins.SLOTS).doc("""
                                    zip(*iterables, strict=False) --> Yield tuples until an input is exhausted.

                                       >>> list(zip('abcdefg', range(3), range(4)))
                                       [('a', 0, 0), ('b', 1, 1), ('c', 2, 2)]

                                    The zip object yields n-length tuples, where n is the number of iterables
                                    passed as positional arguments to zip().  The i-th element in every tuple
                                    comes from the i-th iterable argument to zip().  This continues until the
                                    shortest argument is exhausted.

                                    If strict is true and one of the arguments is exhausted before the others,
                                    raise a ValueError.""")),
    PThreadLocal("_local", PythonObject, newBuilder().publishInModule(J__THREAD).basetype().weakListOffset(40).slots(ThreadLocalBuiltins.SLOTS)),
    PLock("LockType", PythonObject, newBuilder().publishInModule(J__THREAD).weakListOffset(24).slots(CommonLockBuiltins.SLOTS, LockTypeBuiltins.SLOTS)),
    PRLock("RLock", PythonObject, newBuilder().publishInModule(J__THREAD).basetype().weakListOffset(40).slots(CommonLockBuiltins.SLOTS, RLockBuiltins.SLOTS)),
    PThreadHandle("_ThreadHandle", PythonObject, newBuilder().publishInModule(J__THREAD).slots(ThreadHandleBuiltins.SLOTS)),
    PSemLock("SemLock", PythonObject, newBuilder().publishInModule("_multiprocessing").basetype().slots(SemLockBuiltins.SLOTS)),
    PSocket("socket", PythonObject, newBuilder().publishInModule(J__SOCKET).basetype().slots(SocketBuiltins.SLOTS)),
    PStaticmethod("staticmethod", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().addDict(24).slots(StaticmethodBuiltins.SLOTS).doc("""
                    staticmethod(function, /)
                    --

                    Convert a function to be a static method.

                    A static method does not receive an implicit first argument.
                    To declare a static method, use this idiom:

                         class C:
                             @staticmethod
                             def f(arg1, arg2, argN):
                                 ...

                    It can be called either on the class (e.g. C.f()) or on an instance
                    (e.g. C().f()). Both the class and the instance are ignored, and
                    neither is passed implicitly as the first argument to the method.

                    Static methods in Python are similar to those found in Java or C++.
                    For a more advanced concept, see the classmethod builtin.""")),
    PClassmethod("classmethod", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().addDict(24).slots(ClassmethodBuiltins.SLOTS).doc("""
                    classmethod(function, /)
                    --

                    Convert a function to be a class method.

                    A class method receives the class as implicit first argument,
                    just like an instance method receives the instance.
                    To declare a class method, use this idiom:

                      class C:
                          @classmethod
                          def f(cls, arg1, arg2, argN):
                              ...

                    It can be called either on the class (e.g. C.f()) or on an instance
                    (e.g. C().f()).  The instance is ignored except for its class.
                    If a class method is called for a derived class, the derived class
                    object is passed as the implied first argument.

                    Class methods are different than C++ or Java static methods.
                    If you want those, see the staticmethod builtin.""")),
    PInstancemethod("instancemethod", PythonObject, newBuilder().basetype().haveGC().addDict().slots(InstancemethodBuiltins.SLOTS).doc("""
                    instancemethod(function)

                    Bind a function to a class.""")),
    PScandirIterator("ScandirIterator", PythonObject, newBuilder().moduleName(J_POSIX).disallowInstantiation().slots(ScandirIteratorBuiltins.SLOTS)),
    PDirEntry("DirEntry", PythonObject, newBuilder().publishInModule(J_POSIX).disallowInstantiation().slots(DirEntryBuiltins.SLOTS)),
    LsprofProfiler("Profiler", PythonObject, newBuilder().publishInModule("_lsprof").basetype().slots(ProfilerBuiltins.SLOTS)),
    PStruct("Struct", PythonObject, newBuilder().publishInModule(J__STRUCT).basetype().weakListOffset(48).slots(StructBuiltins.SLOTS)),
    PStructUnpackIterator("unpack_iterator", PythonObject, newBuilder().publishInModule(J__STRUCT).basetype().slots(StructUnpackIteratorBuiltins.SLOTS)),
    Pickler("Pickler", PythonObject, newBuilder().publishInModule("_pickle").basetype().slots(PicklerBuiltins.SLOTS).doc("""
                    Pickler(file, protocol=None, fix_imports=True, buffer_callback=None)
                    --

                    This takes a binary file for writing a pickle data stream.

                    The optional *protocol* argument tells the pickler to use the given
                    protocol; supported protocols are 0, 1, 2, 3, 4 and 5.  The default
                    protocol is 4. It was introduced in Python 3.4, and is incompatible
                    with previous versions.

                    Specifying a negative protocol version selects the highest protocol
                    version supported.  The higher the protocol used, the more recent the
                    version of Python needed to read the pickle produced.

                    The *file* argument must have a write() method that accepts a single
                    bytes argument. It can thus be a file object opened for binary
                    writing, an io.BytesIO instance, or any other custom object that meets
                    this interface.

                    If *fix_imports* is True and protocol is less than 3, pickle will try
                    to map the new Python 3 names to the old module names used in Python
                    2, so that the pickle data stream is readable with Python 2.

                    If *buffer_callback* is None (the default), buffer views are
                    serialized into *file* as part of the pickle stream.

                    If *buffer_callback* is not None, then it can be called any number
                    of times with a buffer view.  If the callback returns a false value
                    (such as None), the given buffer is out-of-band; otherwise the
                    buffer is serialized in-band, i.e. inside the pickle stream.

                    It is an error if *buffer_callback* is not None and *protocol*
                    is None or smaller than 5.""")),
    PicklerMemoProxy("PicklerMemoProxy", PythonObject, newBuilder().publishInModule("_pickle").basetype().slots(PicklerMemoProxyBuiltins.SLOTS)),
    UnpicklerMemoProxy("UnpicklerMemoProxy", PythonObject, newBuilder().publishInModule("_pickle").basetype().slots(UnpicklerMemoProxyBuiltins.SLOTS)),
    Unpickler("Unpickler", PythonObject, newBuilder().publishInModule("_pickle").basetype().slots(UnpicklerBuiltins.SLOTS)),
    PickleBuffer("PickleBuffer", PythonObject, newBuilder().publishInModule("_pickle").basetype().weakListOffset(96).slots(PickleBufferBuiltins.SLOTS)),

    // Errors and exceptions:

    // everything after BaseException is considered to be an exception
    PBaseException("BaseException", PythonObject, newBuilder().publishInModule(J_BUILTINS).basetype().haveGC().baseExceptionSubclass().addDict(16).slots(BaseExceptionBuiltins.SLOTS).doc("""
                    Common base class for all exceptions""")),
    PBaseExceptionGroup("BaseExceptionGroup", PBaseException, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(BaseExceptionGroupBuiltins.SLOTS).doc("""
                    A combination of multiple unrelated exceptions.""")),
    SystemExit("SystemExit", PBaseException, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(SystemExitBuiltins.SLOTS)),
    KeyboardInterrupt("KeyboardInterrupt", PBaseException, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    GeneratorExit("GeneratorExit", PBaseException, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    Exception("Exception", PBaseException, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    InterpreterError("InterpreterError", Exception, newBuilder().basetype().addDict().doc("""
                    A cross-interpreter operation failed""")),
    InterpreterNotFoundError("InterpreterNotFoundError", InterpreterError, newBuilder().basetype().addDict().doc("""
                    An interpreter was not found""")),
    ReferenceError("ReferenceError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    RuntimeError("RuntimeError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    PythonFinalizationError("PythonFinalizationError", RuntimeError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().doc("""
                    Operation blocked during Python finalization.""")),
    NotImplementedError("NotImplementedError", RuntimeError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    SyntaxError("SyntaxError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(SyntaxErrorBuiltins.SLOTS)),
    IncompleteInputError("_IncompleteInputError", SyntaxError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(SyntaxErrorBuiltins.SLOTS).doc("incomplete input.")),
    IndentationError("IndentationError", SyntaxError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(SyntaxErrorBuiltins.SLOTS)),
    TabError("TabError", IndentationError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(SyntaxErrorBuiltins.SLOTS)),
    SystemError("SystemError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    TypeError("TypeError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ValueError("ValueError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    NotShareableError("NotShareableError", ValueError, newBuilder().basetype().addDict()),
    StopIteration("StopIteration", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(StopIterationBuiltins.SLOTS)),
    StopAsyncIteration("StopAsyncIteration", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ArithmeticError("ArithmeticError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    FloatingPointError("FloatingPointError", ArithmeticError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    OverflowError("OverflowError", ArithmeticError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ZeroDivisionError("ZeroDivisionError", ArithmeticError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    AssertionError("AssertionError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    AttributeError("AttributeError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(AttributeErrorBuiltins.SLOTS)),
    BufferError("BufferError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    EOFError("EOFError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ImportError("ImportError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(ImportErrorBuiltins.SLOTS)),
    ModuleNotFoundError("ModuleNotFoundError", ImportError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    LookupError("LookupError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    IndexError("IndexError", LookupError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    KeyError("KeyError", LookupError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(KeyErrorBuiltins.SLOTS)),
    MemoryError("MemoryError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    NameError("NameError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(NameErrorBuiltins.SLOTS)),
    UnboundLocalError("UnboundLocalError", NameError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    OSError("OSError", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(OsErrorBuiltins.SLOTS)),
    BlockingIOError("BlockingIOError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ChildProcessError("ChildProcessError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ConnectionError("ConnectionError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    BrokenPipeError("BrokenPipeError", ConnectionError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ConnectionAbortedError("ConnectionAbortedError", ConnectionError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ConnectionRefusedError("ConnectionRefusedError", ConnectionError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ConnectionResetError("ConnectionResetError", ConnectionError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    FileExistsError("FileExistsError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    FileNotFoundError("FileNotFoundError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    InterruptedError("InterruptedError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    IsADirectoryError("IsADirectoryError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    NotADirectoryError("NotADirectoryError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    PermissionError("PermissionError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ProcessLookupError("ProcessLookupError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    TimeoutError("TimeoutError", OSError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ZLibError("error", Exception, newBuilder().publishInModule("zlib").basetype().addDict()),
    CSVError("Error", Exception, newBuilder().publishInModule("_csv").basetype().addDict()),
    PyExpatError("error", Exception, newBuilder().publishInModule("pyexpat").basetype().addDict()),
    LZMAError("LZMAError", Exception, newBuilder().publishInModule("_lzma").basetype().addDict()),
    StructError("error", Exception, newBuilder().publishInModule(J__STRUCT).moduleName("struct").basetype().addDict()),
    PickleError("PickleError", Exception, newBuilder().publishInModule("_pickle").basetype().addDict()),
    PicklingError("PicklingError", PickleError, newBuilder().publishInModule("_pickle").basetype().addDict()),
    UnpicklingError("UnpicklingError", PickleError, newBuilder().publishInModule("_pickle").basetype().addDict()),
    SignalItimerError("itimer_error", OSError, newBuilder().publishInModule(J__SIGNAL).moduleName(J_SIGNAL).basetype().addDict()),
    SocketGAIError("gaierror", OSError, newBuilder().publishInModule(J__SOCKET).basetype().addDict()),
    SocketHError("herror", OSError, newBuilder().publishInModule(J__SOCKET).basetype().addDict()),
    BinasciiError("Error", ValueError, newBuilder().publishInModule("binascii").basetype().addDict()),
    BinasciiIncomplete("Incomplete", Exception, newBuilder().publishInModule("binascii").basetype().addDict()),
    SSLError("SSLError", OSError, newBuilder().publishInModule(J__SSL).basetype().addDict().slots(SSLErrorBuiltins.SLOTS)),
    SSLZeroReturnError("SSLZeroReturnError", SSLError, newBuilder().publishInModule(J__SSL).basetype().addDict()),
    SSLWantReadError("SSLWantReadError", SSLError, newBuilder().publishInModule(J__SSL).basetype().addDict()),
    SSLWantWriteError("SSLWantWriteError", SSLError, newBuilder().publishInModule(J__SSL).basetype().addDict()),
    SSLSyscallError("SSLSyscallError", SSLError, newBuilder().publishInModule(J__SSL).basetype().addDict()),
    SSLEOFError("SSLEOFError", SSLError, newBuilder().publishInModule(J__SSL).basetype().addDict()),
    SSLCertVerificationError("SSLCertVerificationError", SSLError, newBuilder().publishInModule(J__SSL).basetype().addDict()),

    // todo: all OS errors

    UnicodeError("UnicodeError", ValueError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    UnicodeDecodeError("UnicodeDecodeError", UnicodeError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(UnicodeDecodeErrorBuiltins.SLOTS)),
    UnicodeEncodeError("UnicodeEncodeError", UnicodeError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(UnicodeEncodeErrorBuiltins.SLOTS)),
    UnicodeTranslateError("UnicodeTranslateError", UnicodeError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict().slots(UnicodeTranslateErrorBuiltins.SLOTS)),
    RecursionError("RecursionError", RuntimeError, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),

    /*
     * _io.UnsupportedOperation inherits from ValueError and OSError done currently within
     * IOModuleBuiltins class
     */
    IOUnsupportedOperation("UnsupportedOperation", OSError, newBuilder().publishInModule("io").basetype().addDict()),

    Empty("Empty", Exception, newBuilder().publishInModule("_queue").basetype().addDict()),

    UnsupportedMessage("UnsupportedMessage", Exception, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict()),

    // warnings
    Warning("Warning", Exception, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    BytesWarning("BytesWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    DeprecationWarning("DeprecationWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    FutureWarning("FutureWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ImportWarning("ImportWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    PendingDeprecationWarning("PendingDeprecationWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    ResourceWarning("ResourceWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    RuntimeWarning("RuntimeWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    SyntaxWarning("SyntaxWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    UnicodeWarning("UnicodeWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    UserWarning("UserWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),
    EncodingWarning("EncodingWarning", Warning, newBuilder().publishInModule(J_BUILTINS).basetype().addDict()),

    // Foreign
    ForeignObject("ForeignObject", PythonObject, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation().slots(ForeignObjectBuiltins.SLOTS)),
    ForeignNumber(
                    "ForeignNumber",
                    ForeignObject,
                    newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation().slots(ForeignNumberBuiltins.SLOTS)),
    ForeignBoolean(
                    "ForeignBoolean",
                    ForeignNumber,
                    newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation().slots(ForeignBooleanBuiltins.SLOTS)),
    ForeignAbstractClass("ForeignAbstractClass", ForeignObject, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation().slots(ForeignAbstractClassBuiltins.SLOTS)),
    ForeignExecutable("ForeignExecutable", ForeignObject, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation().slots(ForeignExecutableBuiltins.SLOTS)),
    ForeignInstantiable("ForeignInstantiable", ForeignObject, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().slots(ForeignInstantiableBuiltins.SLOTS)),
    ForeignIterable("ForeignIterable", ForeignObject, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation().slots(ForeignIterableBuiltins.SLOTS)),

    // bz2
    BZ2Compressor("BZ2Compressor", PythonObject, newBuilder().publishInModule("_bz2").basetype().slots(BZ2CompressorBuiltins.SLOTS)),
    BZ2Decompressor("BZ2Decompressor", PythonObject, newBuilder().publishInModule("_bz2").basetype().slots(BZ2DecompressorBuiltins.SLOTS)),

    // lzma
    PLZMACompressor("LZMACompressor", PythonObject, newBuilder().publishInModule("_lzma").basetype().slots(LZMACompressorBuiltins.SLOTS)),
    PLZMADecompressor("LZMADecompressor", PythonObject, newBuilder().publishInModule("_lzma").basetype().slots(LZMADecompressorBuiltins.SLOTS)),

    // zlib
    ZlibCompress("Compress", PythonObject, newBuilder().publishInModule("zlib").disallowInstantiation()),
    ZlibDecompress("Decompress", PythonObject, newBuilder().publishInModule("zlib").disallowInstantiation()),
    ZlibDecompressor("_ZlibDecompressor", PythonObject, newBuilder().publishInModule("zlib").basetype().addDict().slots(ZlibDecompressorBuiltins.SLOTS).doc("""
                    _ZlibDecompressor(wbits=15, zdict=b'')
                    --

                    Create a decompressor object for decompressing data incrementally.

                      wbits = 15
                      zdict
                         The predefined compression dictionary. This is a sequence of bytes
                         (such as a bytes object) containing subsequences that are expected
                         to occur frequently in the data that is to be compressed. Those
                         subsequences that are expected to be most common should come at the
                         end of the dictionary. This must be the same dictionary as used by the
                         compressor that produced the input data.

                    """)),

    // io
    PIOBase("_IOBase", PythonObject, newBuilder().publishInModule("_io").basetype().heaptype().addDict().weakListOffset(24).slots(IOBaseBuiltins.SLOTS)),
    PRawIOBase("_RawIOBase", PIOBase, newBuilder().publishInModule("_io").basetype().weakListOffset(24).slots(IOBaseBuiltins.SLOTS)),
    PTextIOBase("_TextIOBase", PIOBase, newBuilder().publishInModule("_io").basetype().weakListOffset(24).slots(IOBaseBuiltins.SLOTS)),
    PBufferedIOBase("_BufferedIOBase", PIOBase, newBuilder().publishInModule("_io").basetype().weakListOffset(24).slots(IOBaseBuiltins.SLOTS)),
    PBufferedReader(
                    "BufferedReader",
                    PBufferedIOBase,
                    newBuilder().publishInModule("_io").basetype().addDict().weakListOffset(144).slots(BufferedReaderMixinBuiltins.SLOTS, BufferedIOMixinBuiltins.SLOTS, BufferedReaderBuiltins.SLOTS)),
    PBufferedWriter("BufferedWriter", PBufferedIOBase, newBuilder().publishInModule("_io").basetype().addDict().weakListOffset(144).slots(BufferedIOMixinBuiltins.SLOTS, BufferedWriterBuiltins.SLOTS)),
    PBufferedRWPair("BufferedRWPair", PBufferedIOBase, newBuilder().publishInModule("_io").basetype().addDict().weakListOffset(40).slots(BufferedRWPairBuiltins.SLOTS)),
    PBufferedRandom(
                    "BufferedRandom",
                    PBufferedIOBase,
                    newBuilder().publishInModule("_io").basetype().addDict().weakListOffset(144).slots(BufferedReaderMixinBuiltins.SLOTS, BufferedIOMixinBuiltins.SLOTS, BufferedRandomBuiltins.SLOTS)),
    PWindowsConsoleIO("_WindowsConsoleIO", PRawIOBase, newBuilder().moduleName("_io").basetype().addDict().slots(WindowsConsoleIOBuiltins.SLOTS)),
    PFileIO("FileIO", PRawIOBase, newBuilder().publishInModule("_io").basetype().addDict().weakListOffset(32).slots(FileIOBuiltins.SLOTS)),
    PTextIOWrapper("TextIOWrapper", PTextIOBase, newBuilder().publishInModule("_io").basetype().addDict().weakListOffset(176).slots(TextIOWrapperBuiltins.SLOTS)),
    PIncrementalNewlineDecoder("IncrementalNewlineDecoder", PythonObject, newBuilder().publishInModule("_io").basetype().slots(IncrementalNewlineDecoderBuiltins.SLOTS)),
    PStringIO("StringIO", PTextIOBase, newBuilder().publishInModule("_io").basetype().addDict().weakListOffset(112).slots(StringIOBuiltins.SLOTS)),
    PBytesIO("BytesIO", PBufferedIOBase, newBuilder().publishInModule("_io").basetype().addDict().weakListOffset(48).slots(BytesIOBuiltins.SLOTS)),
    PBytesIOBuf("_BytesIOBuffer", PythonObject, newBuilder().moduleName("_io").basetype().haveGC()),

    PStatResult(
                    "stat_result",
                    PTuple,
                    newBuilder().publishInModule("os").slots(StructSequenceBuiltins.SLOTS, StatResultBuiltins.SLOTS).doc("""
                                    stat_result: Result from stat, fstat, or lstat.

                                    This object may be accessed either as a tuple of
                                      (mode, ino, dev, nlink, uid, gid, size, atime, mtime, ctime)
                                    or via the attributes st_mode, st_ino, st_dev, st_nlink, st_uid, and so on.

                                    Posix/windows: If your platform supports st_blksize, st_blocks, st_rdev,
                                    or st_flags, they are available as attributes only.

                                    See os.stat for more information.""")),
    PStatvfsResult("statvfs_result", PTuple, newBuilder().publishInModule("os").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    statvfs_result: Result from statvfs or fstatvfs.

                    This object may be accessed either as a tuple of
                      (bsize, frsize, blocks, bfree, bavail, files, ffree, favail, flag, namemax),
                    or via the attributes f_bsize, f_frsize, f_blocks, f_bfree, and so on.

                    See os.statvfs for more information.""")),
    PTerminalSize("terminal_size", PTuple, newBuilder().publishInModule("os").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    A tuple of (columns, lines) for holding terminal window size""")),
    PUnameResult("uname_result", PTuple, newBuilder().publishInModule(J_POSIX).slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    uname_result: Result from os.uname().

                    This object may be accessed either as a tuple of
                      (sysname, nodename, release, version, machine),
                    or via the attributes sysname, nodename, release, version, and machine.

                    See os.uname for more information.""")),
    PStructTime("struct_time", PTuple, newBuilder().publishInModule("time").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    The time value as returned by gmtime(), localtime(), and strptime(), and
                     accepted by asctime(), mktime() and strftime().  May be considered as a
                     sequence of 9 integers.

                     Note that several fields' values are not the same as those defined by
                     the C language standard for struct tm.  For example, the value of the
                     field tm_year is the actual year, not year - 1900.  See individual
                     fields' descriptions for details.""")),
    PProfilerEntry("profiler_entry", PTuple, newBuilder().publishInModule("_lsprof").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS)),
    PProfilerSubentry("profiler_subentry", PTuple, newBuilder().publishInModule("_lsprof").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS)),
    PStructPasswd("struct_passwd", PTuple, newBuilder().publishInModule("pwd").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    pwd.struct_passwd: Results from getpw*() routines.

                    This object may be accessed either as a tuple of
                      (pw_name,pw_passwd,pw_uid,pw_gid,pw_gecos,pw_dir,pw_shell)
                    or via the object attributes as named in the above tuple.""")),
    PStructRusage("struct_rusage", PTuple, newBuilder().publishInModule("resource").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    struct_rusage: Result from getrusage.

                    This object may be accessed either as a tuple of
                        (utime,stime,maxrss,ixrss,idrss,isrss,minflt,majflt,
                        nswap,inblock,oublock,msgsnd,msgrcv,nsignals,nvcsw,nivcsw)
                    or via the attributes ru_utime, ru_stime, ru_maxrss, and so on.""")),
    PVersionInfo("version_info", PTuple, newBuilder().publishInModule("sys").disallowInstantiation().slots(StructSequenceBuiltins.SLOTS).doc("""
                    sys.version_info

                    Version information as a named tuple.""")),
    PWindowsVersion("getwindowsversion", PTuple, newBuilder().moduleName("sys").disallowInstantiation().slots(StructSequenceBuiltins.SLOTS).doc("""
                    sys.getwindowsversion

                    Return info about the running version of Windows as a named tuple.""")),
    PFlags("flags", PTuple, newBuilder().publishInModule("sys").disallowInstantiation().slots(StructSequenceBuiltins.SLOTS).doc("""
                    sys.flags

                    Flags provided through command line arguments or environment vars.""")),
    PFloatInfo("float_info", PTuple, newBuilder().publishInModule("sys").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    sys.float_info

                    A named tuple holding information about the float type. It contains low level
                    information about the precision and internal representation. Please study
                    your system's :file:`float.h` for more information.""")),
    PIntInfo("int_info", PTuple, newBuilder().publishInModule("sys").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    sys.int_info

                    A named tuple that holds information about Python's
                    internal representation of integers.  The attributes are read only.""")),
    PHashInfo("hash_info", PTuple, newBuilder().publishInModule("sys").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    hash_info

                    A named tuple providing parameters used for computing
                    hashes. The attributes are read only.""")),
    PThreadInfo("thread_info", PTuple, newBuilder().publishInModule("sys").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                    sys.thread_info

                    A named tuple holding information about the thread implementation.""")),
    PUnraisableHookArgs(
                    "UnraisableHookArgs",
                    PTuple,
                    newBuilder().publishInModule("sys").slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                                    UnraisableHookArgs

                                    Type used to pass arguments to sys.unraisablehook.""")),
    PExceptHookArgs(
                    "_ExceptHookArgs",
                    PTuple,
                    newBuilder().publishInModule(J__THREAD).slots(StructSequenceBuiltins.SLOTS, InstantiableStructSequenceBuiltins.SLOTS).doc("""
                                    _ExceptHookArgs

                                    Type used to pass arguments to _thread._excepthook.""")),
    PSSLSession("SSLSession", PythonObject, newBuilder().publishInModule(J__SSL).disallowInstantiation()),
    PSSLCertificate("Certificate", PythonObject, newBuilder().publishInModule(J__SSL).disallowInstantiation().slots(SSLCertificateBuiltins.SLOTS)),
    PSSLContext("_SSLContext", PythonObject, newBuilder().publishInModule(J__SSL).basetype().slots(SSLContextBuiltins.SLOTS)),
    PSSLSocket("_SSLSocket", PythonObject, newBuilder().publishInModule(J__SSL).basetype()),
    PMemoryBIO("MemoryBIO", PythonObject, newBuilder().publishInModule(J__SSL).basetype().slots(MemoryBIOBuiltins.SLOTS)),

    // itertools
    PTee("_tee", PythonObject, newBuilder().publishInModule("itertools").weakListOffset(32).slots(TeeBuiltins.SLOTS)),
    PTeeDataObject("_tee_dataobject", PythonObject, newBuilder().publishInModule("itertools").slots(TeeDataObjectBuiltins.SLOTS)),
    PAccumulate("accumulate", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(AccumulateBuiltins.SLOTS).doc("""
                    accumulate(iterable) --> accumulate object

                    Return series of accumulated sums.""")),
    PCombinations("combinations", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(CombinationsBuiltins.SLOTS).doc("""
                    combinations(iterable, r) --> combinations object

                    Return successive r-length combinations of elements in the iterable.

                    combinations(range(4), 3) --> (0,1,2), (0,1,3), (0,2,3), (1,2,3)""")),
    PCombinationsWithReplacement(
                    "combinations_with_replacement",
                    PythonObject,
                    newBuilder().publishInModule("itertools").basetype().slots(CombinationsBuiltins.SLOTS, CombinationsWithReplacementBuiltins.SLOTS).doc("""
                                    combinations_with_replacement(iterable, r) --> combinations_with_replacement object

                                    Return successive r-length combinations of elements in the iterable
                                    allowing individual elements to have successive repeats.
                                        combinations_with_replacement('ABC', 2) --> AA AB AC BB BC CC""")),
    PCompress("compress", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(CompressBuiltins.SLOTS).doc("""
                    Make an iterator that filters elements from *data* returning
                    only those that have a corresponding element in *selectors* that evaluates to
                    ``True``.  Stops when either the *data* or *selectors* iterables has been
                    exhausted.
                    Equivalent to::

                    \tdef compress(data, selectors):
                    \t\t# compress('ABCDEF', [1,0,1,0,1,1]) --> A C E F
                    \t\treturn (d for d, s in zip(data, selectors) if s)""")),
    PCycle("cycle", PythonObject, newBuilder().publishInModule("itertools").basetype().haveGC().slots(CycleBuiltins.SLOTS).doc("""
                    Make an iterator returning elements from the iterable and
                        saving a copy of each. When the iterable is exhausted, return
                        elements from the saved copy. Repeats indefinitely.

                        Equivalent to :

                        def cycle(iterable):
                        \tsaved = []
                        \tfor element in iterable:
                        \t\tyield element
                        \t\tsaved.append(element)
                        \twhile saved:
                        \t\tfor element in saved:
                        \t\t\tyield element""")),
    PDropwhile("dropwhile", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(DropwhileBuiltins.SLOTS).doc("""
                    dropwhile(predicate, iterable) --> dropwhile object

                    Drop items from the iterable while predicate(item) is true.
                    Afterwards, return every element until the iterable is exhausted.""")),
    PFilterfalse("filterfalse", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(FilterfalseBuiltins.SLOTS).doc("""
                    filterfalse(function or None, sequence) --> filterfalse object

                    Return those items of sequence for which function(item) is false.
                    If function is None, return the items that are false.""")),
    PGroupBy("groupby", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(GroupByBuiltins.SLOTS).doc("""
                    Make an iterator that returns consecutive keys and groups from the
                    iterable. The key is a function computing a key value for each
                    element. If not specified or is None, key defaults to an identity
                    function and returns the element unchanged. Generally, the
                    iterable needs to already be sorted on the same key function.

                    The returned group is itself an iterator that shares the
                    underlying iterable with groupby(). Because the source is shared,
                    when the groupby object is advanced, the previous group is no
                    longer visible. So, if that data is needed later, it should be
                    stored as a list:

                    \tgroups = []
                    \tuniquekeys = []
                    \tfor k, g in groupby(data, keyfunc):
                    \t\tgroups.append(list(g))      # Store group iterator as a list
                    \t\tuniquekeys.append(k)""")),
    PGrouper("grouper", PythonObject, newBuilder().publishInModule("itertools").slots(GrouperBuiltins.SLOTS)),
    PPairwise("pairwise", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(PairwiseBuiltins.SLOTS).doc("""
                    Return an iterator of overlapping pairs taken from the input iterator.

                        s -> (s0,s1), (s1,s2), (s2, s3), ...""")),
    PPermutations("permutations", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(PermutationsBuiltins.SLOTS).doc("""
                    permutations(iterable[, r]) --> permutations object

                    Return successive r-length permutations of elements in the iterable.

                    permutations(range(3), 2) --> (0,1), (0,2), (1,0), (1,2), (2,0), (2,1)""")),
    PProduct("product", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(ProductBuiltins.SLOTS).doc("""
                    Cartesian product of input iterables.

                    Equivalent to nested for-loops in a generator expression. For example,
                     ``product(A, B)`` returns the same as ``((x,y) for x in A for y in B)``.

                    The nested loops cycle like an odometer with the rightmost element advancing
                     on every iteration.  This pattern creates a lexicographic ordering so that if
                     the input's iterables are sorted, the product tuples are emitted in sorted
                     order.

                    To compute the product of an iterable with itself, specify the number of
                     repetitions with the optional *repeat* keyword argument.  For example,
                     ``product(A, repeat=4)`` means the same as ``product(A, A, A, A)``.

                    This function is equivalent to the following code, except that the
                     actual implementation does not build up intermediate results in memory::

                    def product(*args, **kwds):
                    \t# product('ABCD', 'xy') --> Ax Ay Bx By Cx Cy Dx Dy
                    \t# product(range(2), repeat=3) --> 000 001 010 011 100 101 110 111
                    \tpools = map(tuple, args) * kwds.get('repeat', 1)
                    \tresult = [[]]
                    \tfor pool in pools:
                    \t\tresult = [x+[y] for x in result for y in pool]
                    \tfor prod in result:
                    \t\tyield tuple(prod)""")),
    PRepeat("repeat", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(RepeatBuiltins.SLOTS).doc("""
                    repeat(object [,times]) -> create an iterator which returns the object
                    for the specified number of times.  If not specified, returns the object
                    endlessly.""")),
    PChain("chain", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(ChainBuiltins.SLOTS).doc("""
                    Return a chain object whose .__next__() method returns elements from the
                    first iterable until it is exhausted, then elements from the next
                    iterable, until all of the iterables are exhausted.""")),
    PCount("count", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(CountBuiltins.SLOTS)),
    PIslice("islice", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(IsliceBuiltins.SLOTS)),
    PStarmap("starmap", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(StarmapBuiltins.SLOTS).doc("""
                    starmap(function, sequence) --> starmap object

                    Return an iterator whose values are returned from the function evaluated
                    with an argument tuple taken from the given sequence.""")),
    PTakewhile("takewhile", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(TakewhileBuiltins.SLOTS).doc("""
                    Make an iterator that returns elements from the iterable as
                    long as the predicate is true.

                    Equivalent to :

                    def takewhile(predicate, iterable):
                    \tfor x in iterable:
                    \t\tif predicate(x):
                    \t\t\tyield x
                    \t\telse:
                    \t\t\tbreak""")),
    PZipLongest("zip_longest", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(ZipLongestBuiltins.SLOTS).doc("""
                    zip_longest(iter1 [,iter2 [...]], [fillvalue=None]) --> zip_longest object

                    Return a zip_longest object whose .next() method returns a tuple where
                    the i-th element comes from the i-th iterable argument.  The .next()
                    method continues until the longest iterable in the argument sequence
                    is exhausted and then it raises StopIteration.  When the shorter iterables
                    are exhausted, the fillvalue is substituted in their place.  The fillvalue
                    defaults to None or can be specified by a keyword argument.""")),
    PBatched("batched", PythonObject, newBuilder().publishInModule("itertools").basetype().slots(BatchedBuiltins.SLOTS).doc("""
                    batched(iterable, n, *, strict=False)
                    --

                    Batch data into tuples of length n. The last batch may be shorter than n.

                    Loops over the input iterable and accumulates data into tuples
                    up to size n.  The input is consumed lazily, just enough to
                    fill a batch.  The result is yielded as soon as a batch is full
                    or when the input iterable is exhausted.

                    \t>>> for batch in batched('ABCDEFG', 3):
                    \t...     print(batch)
                    \t...
                    \t('A', 'B', 'C')
                    \t('D', 'E', 'F')
                    \t('G',)

                    If "strict" is True, raises a ValueError if the final batch is shorter
                    than n.""")),

    // json
    JSONScanner(
                    "Scanner",
                    PythonObject,
                    newBuilder().publishInModule("_json").basetype().slots(JSONScannerBuiltins.SLOTS).doc("""
                                    JSON scanner object""")),
    JSONEncoder(
                    "Encoder",
                    PythonObject,
                    newBuilder().publishInModule("_json").basetype().slots(JSONEncoderBuiltins.SLOTS).doc("""
                                    _iterencode(obj, _current_indent_level) -> iterable""")),
    XMLParser(
                    "xmlparser",
                    PythonObject,
                    newBuilder().publishInModule("pyexpat").basetype().disallowInstantiation().slots(XMLParserBuiltins.SLOTS).doc("""
                                    pyexpat XML parser object""")),

    // datetime
    PDate(
                    "date",
                    PythonObject,
                    newBuilder().moduleName("datetime").publishInModule("_datetime").basetype().slots(DateBuiltins.SLOTS).doc("")),

    PTime(
                    "time",
                    PythonObject,
                    newBuilder().moduleName("datetime").publishInModule("_datetime").basetype().slots(TimeBuiltins.SLOTS).doc("""
                                    time([hour[, minute[, second[, microsecond[, tzinfo]]]]]) --> a time object

                                    All arguments are optional. tzinfo may be None, or an instance of
                                    a tzinfo subclass. The remaining arguments may be ints.
                                    """)),

    PDateTime(
                    "datetime",
                    PDate,
                    newBuilder().moduleName("datetime").publishInModule("_datetime").basetype().slots(DateTimeBuiltins.SLOTS).doc("""
                                    datetime(year, month, day[, hour[, minute[, second[, microsecond[,tzinfo]]]]])

                                    The year, month and day arguments are required. tzinfo may be None, or an
                                    instance of a tzinfo subclass. The remaining arguments may be ints.
                                    """)),

    PIsoCalendarDate(
                    "IsoCalendarDate",
                    PTuple,
                    newBuilder().moduleName("datetime").publishInModule("_datetime").slots(StructSequenceBuiltins.SLOTS).doc("""
                                    The result of date.isocalendar() or datetime.isocalendar()

                                    This object may be accessed either as a tuple of
                                      ((year, week, weekday)
                                    or via the object attributes as named in the above tuple.""")),

    PTimeDelta(
                    "timedelta",
                    PythonObject,
                    newBuilder().moduleName("datetime").publishInModule("_datetime").basetype().slots(TimeDeltaBuiltins.SLOTS).doc("""
                                    Difference between two datetime values.

                                    timedelta(days=0, seconds=0, microseconds=0, milliseconds=0, minutes=0, hours=0, weeks=0)

                                    All arguments are optional and default to 0.
                                    Arguments may be integers or floats, and may be positive or negative.""")),
    PTzInfo(
                    "tzinfo",
                    PythonObject,
                    newBuilder().moduleName("datetime").publishInModule("_datetime").basetype().slots(TzInfoBuiltins.SLOTS).doc("Abstract base class for time zone info objects.")),

    PTimezone(
                    "timezone",
                    PTzInfo,
                    newBuilder().moduleName("datetime").publishInModule("_datetime").slots(TimeZoneBuiltins.SLOTS).doc("Fixed offset from UTC implementation of tzinfo.")),

    // foreign datetime
    ForeignDate("ForeignDate", PDate, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation()),
    ForeignTime("ForeignTime", PTime, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation()),
    ForeignDateTime("ForeignDateTime", PDateTime, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation()),
    ForeignTimeZone("ForeignTimeZone", PTzInfo, newBuilder().publishInModule(J_POLYGLOT).basetype().addDict().disallowInstantiation().slots(ForeignTimeZoneBuiltins.SLOTS)),

    // re
    PPattern(
                    "Pattern",
                    PythonObject,
                    newBuilder().moduleName("re").publishInModule("_sre").weakListOffset(64).slots(PatternBuiltins.SLOTS).doc("Compiled regular expression object.")),

    PMatch(
                    "Match",
                    PythonObject,
                    newBuilder().moduleName("re").publishInModule("_sre").slots(MatchBuiltins.SLOTS).doc(
                                    "The result of re.match() and re.search().\nMatch objects always have a boolean value of True.")),

    SRETemplate(
                    "SRE_Template",
                    PythonObject,
                    newBuilder().publishInModule("_sre")),

    SREScanner(
                    "SRE_Scanner",
                    PythonObject,
                    newBuilder().publishInModule("_sre")),

    // csv
    CSVDialect("Dialect", PythonObject, newBuilder().publishInModule("_csv").basetype().slots(CSVDialectBuiltins.SLOTS)),
    CSVReader("reader", PythonObject, newBuilder().moduleName("_csv").basetype().disallowInstantiation().slots(CSVReaderBuiltins.SLOTS)),
    CSVWriter("writer", PythonObject, newBuilder().moduleName("_csv").basetype().disallowInstantiation()),

    // codecs
    PEncodingMap("EncodingMap", PythonObject, newBuilder().disallowInstantiation()),

    // hashlib
    MD5Type("md5", PythonObject, newBuilder().publishInModule(J_MD5).basetype().disallowInstantiation()),
    SHA1Type("sha1", PythonObject, newBuilder().publishInModule(J_SHA1).basetype().disallowInstantiation()),
    SHA224Type("SHA224Type", PythonObject, newBuilder().publishInModule(J_SHA2).basetype().disallowInstantiation()),
    SHA256Type("SHA256Type", PythonObject, newBuilder().publishInModule(J_SHA2).basetype().disallowInstantiation()),
    SHA384Type("SHA384Type", PythonObject, newBuilder().publishInModule(J_SHA2).basetype().disallowInstantiation()),
    SHA512Type("SHA512Type", PythonObject, newBuilder().publishInModule(J_SHA2).basetype().disallowInstantiation()),
    Sha3SHA224Type("sha3_224", PythonObject, newBuilder().publishInModule(J_SHA3).basetype().slots(Sha3Builtins.SLOTS)),
    Sha3SHA256Type("sha3_256", PythonObject, newBuilder().publishInModule(J_SHA3).basetype().slots(Sha3Builtins.SLOTS)),
    Sha3SHA384Type("sha3_384", PythonObject, newBuilder().publishInModule(J_SHA3).basetype().slots(Sha3Builtins.SLOTS)),
    Sha3SHA512Type("sha3_512", PythonObject, newBuilder().publishInModule(J_SHA3).basetype().slots(Sha3Builtins.SLOTS)),
    Sha3Shake128Type("shake_128", PythonObject, newBuilder().publishInModule(J_SHA3).basetype().slots(Sha3Builtins.SLOTS)),
    Sha3Shake256Type("shake_256", PythonObject, newBuilder().publishInModule(J_SHA3).basetype().slots(Sha3Builtins.SLOTS)),
    Blake2bType("blake2b", PythonObject, newBuilder().publishInModule("_blake2").basetype().slots(Blake2bObjectBuiltins.SLOTS)),
    /* Note we reuse the blake2b slots */
    Blake2sType("blake2s", PythonObject, newBuilder().publishInModule("_blake2").basetype().slots(Blake2bObjectBuiltins.SLOTS)),
    HashlibHash("HASH", PythonObject, newBuilder().publishInModule("_hashlib").basetype().disallowInstantiation().slots(HashObjectBuiltins.SLOTS)),
    HashlibHashXof("HASHXOF", HashlibHash, newBuilder().publishInModule("_hashlib").disallowInstantiation()),
    HashlibHmac("HMAC", PythonObject, newBuilder().publishInModule("_hashlib").basetype().disallowInstantiation().slots(HashObjectBuiltins.SLOTS)),
    UnsupportedDigestmodError("UnsupportedDigestmodError", ValueError, newBuilder().publishInModule("_hashlib").basetype().addDict()),

    // _ast (rest of the classes are not builtin, they are generated in AstModuleBuiltins)
    AST("AST", PythonObject, newBuilder().moduleName("ast").publishInModule("_ast").basetype().addDict().slots(AstBuiltins.SLOTS)),

    // _multibytecodec
    MultibyteCodec("MultibyteCodec", PythonObject, newBuilder().publishInModule("_multibytecodec").basetype().addDict().disallowInstantiation()),
    MultibyteIncrementalEncoder("MultibyteIncrementalEncoder", PythonObject, newBuilder().publishInModule("_multibytecodec").basetype().addDict().slots(MultibyteIncrementalEncoderBuiltins.SLOTS)),
    MultibyteIncrementalDecoder("MultibyteIncrementalDecoder", PythonObject, newBuilder().publishInModule("_multibytecodec").basetype().addDict().slots(MultibyteIncrementalDecoderBuiltins.SLOTS)),
    MultibyteStreamReader("MultibyteStreamReader", PythonObject, newBuilder().publishInModule("_multibytecodec").basetype().addDict().slots(MultibyteStreamReaderBuiltins.SLOTS)),
    MultibyteStreamWriter("MultibyteStreamWriter", PythonObject, newBuilder().publishInModule("_multibytecodec").basetype().addDict().slots(MultibyteStreamWriterBuiltins.SLOTS)),

    // decimal
    PDecimal("Decimal", PythonObject, newBuilder().publishInModule("_decimal").moduleName("decimal").basetype().heaptype().haveGC().slots(DecimalBuiltins.SLOTS)),
    PDecimalContext("Context", PythonObject, newBuilder().publishInModule("_decimal").moduleName("decimal").basetype().heaptype().haveGC().slots(DecimalContextBuiltins.SLOTS)),
    PDecimalContextManager("ContextManager", PythonObject, newBuilder().moduleName("decimal").heaptype().haveGC().disallowInstantiation()),
    PDecimalSignalDictMixin("SignalDictMixin", PythonObject, newBuilder().moduleName("decimal").basetype().heaptype().haveGC().slots(DecimalSignalDictBuiltins.SLOTS)),

    // contextvars
    ContextVarsToken("Token", PythonObject, newBuilder().publishInModule(J__CONTEXTVARS).slots(TokenBuiltins.SLOTS)),
    ContextVarsContext("Context", PythonObject, newBuilder().publishInModule(J__CONTEXTVARS).weakListOffset(32).slots(ContextBuiltins.SLOTS)),
    ContextVar("ContextVar", PythonObject, newBuilder().publishInModule(J__CONTEXTVARS).slots(ContextVarBuiltins.SLOTS)),
    // CPython uses separate keys, values, items python types for the iterators.
    ContextIterator("context_iterator", PythonObject, newBuilder().publishInModule(J__CONTEXTVARS).slots(ContextIteratorBuiltins.SLOTS)),

    Capsule("PyCapsule", PythonObject, newBuilder().basetype().slots(CapsuleBuiltins.SLOTS)),

    PTokenizerIter("TokenizerIter", PythonObject, newBuilder().publishInModule("_tokenize").basetype().slots(TokenizerIterBuiltins.SLOTS)),

    PTypeVar(J_TYPE_VAR, PythonObject, newBuilder().publishInModule(J__TYPING).moduleName(J_TYPING).addDict().weakListOffset(-32).slots(TypeVarBuiltins.SLOTS).doc("""
                    Type variable.

                    The preferred way to construct a type variable is via the dedicated
                    syntax for generic functions, classes, and type aliases::

                        class Sequence[T]:  # T is a TypeVar
                            ...

                    This syntax can also be used to create bound and constrained type
                    variables::

                        # S is a TypeVar bound to str
                        class StrSequence[S: str]:
                            ...

                        # A is a TypeVar constrained to str or bytes
                        class StrOrBytesSequence[A: (str, bytes)]:
                            ...

                    However, if desired, reusable type variables can also be constructed
                    manually, like so::

                       T = TypeVar('T')  # Can be anything
                       S = TypeVar('S', bound=str)  # Can be any subtype of str
                       A = TypeVar('A', str, bytes)  # Must be exactly str or bytes

                    Type variables exist primarily for the benefit of static type
                    checkers.  They serve as the parameters for generic types as well
                    as for generic function and type alias definitions.

                    The variance of type variables is inferred by type checkers when they
                    are created through the type parameter syntax and when
                    ``infer_variance=True`` is passed. Manually created type variables may
                    be explicitly marked covariant or contravariant by passing
                    ``covariant=True`` or ``contravariant=True``. By default, manually
                    created type variables are invariant. See PEP 484 and PEP 695 for more
                    details.
                    """)),
    PTypeVarTuple(J_TYPE_VAR_TUPLE, PythonObject, newBuilder().publishInModule(J__TYPING).moduleName(J_TYPING).addDict().weakListOffset(-32).slots(TypeVarTupleBuiltins.SLOTS).doc("""
                    Type variable tuple. A specialized form of type variable that enables
                    variadic generics.

                    The preferred way to construct a type variable tuple is via the
                    dedicated syntax for generic functions, classes, and type aliases,
                    where a single '*' indicates a type variable tuple::

                        def move_first_element_to_last[T, *Ts](tup: tuple[T, *Ts]) -> tuple[*Ts, T]:
                            return (*tup[1:], tup[0])

                    For compatibility with Python 3.11 and earlier, TypeVarTuple objects
                    can also be created as follows::

                        Ts = TypeVarTuple('Ts')  # Can be given any name

                    Just as a TypeVar (type variable) is a placeholder for a single type,
                    a TypeVarTuple is a placeholder for an *arbitrary* number of types. For
                    example, if we define a generic class using a TypeVarTuple::

                        class C[*Ts]: ...

                    Then we can parameterize that class with an arbitrary number of type
                    arguments::

                        C[int]       # Fine
                        C[int, str]  # Also fine
                        C[()]        # Even this is fine

                    For more details, see PEP 646.

                    Note that only TypeVarTuples defined in the global scope can be
                    pickled.
                    """)),
    PParamSpec(J_PARAM_SPEC, PythonObject, newBuilder().publishInModule(J__TYPING).moduleName(J_TYPING).addDict().weakListOffset(-32).slots(ParamSpecBuiltins.SLOTS).doc("""
                    Parameter specification variable.

                    The preferred way to construct a parameter specification is via the
                    dedicated syntax for generic functions, classes, and type aliases,
                    where the use of '**' creates a parameter specification::

                        type IntFunc[**P] = Callable[P, int]

                    For compatibility with Python 3.11 and earlier, ParamSpec objects
                    can also be created as follows::

                        P = ParamSpec('P')

                    Parameter specification variables exist primarily for the benefit of
                    static type checkers.  They are used to forward the parameter types of
                    one callable to another callable, a pattern commonly found in
                    higher-order functions and decorators.  They are only valid when used
                    in ``Concatenate``, or as the first argument to ``Callable``, or as
                    parameters for user-defined Generics. See class Generic for more
                    information on generic types.

                    An example for annotating a decorator::

                        def add_logging[**P, T](f: Callable[P, T]) -> Callable[P, T]:
                            '''A type-safe decorator to add logging to a function.'''
                            def inner(*args: P.args, **kwargs: P.kwargs) -> T:
                                logging.info(f'{f.__name__} was called')
                                return f(*args, **kwargs)
                            return inner

                        @add_logging
                        def add_two(x: float, y: float) -> float:
                            '''Add two numbers together.'''
                            return x + y

                    Parameter specification variables can be introspected. e.g.::

                        >>> P = ParamSpec("P")
                        >>> P.__name__
                        'P'

                    Note that only parameter specification variables defined in the global
                    scope can be pickled.
                    """)),
    PParamSpecArgs(J_PARAM_SPEC_ARGS, PythonObject, newBuilder().publishInModule(J__TYPING).moduleName(J_TYPING).addDict().weakListOffset(-32).slots(ParamSpecArgsBuiltins.SLOTS).doc("""
                    The args for a ParamSpec object.

                    Given a ParamSpec object P, P.args is an instance of ParamSpecArgs.

                    ParamSpecArgs objects have a reference back to their ParamSpec::

                        >>> P = ParamSpec("P")
                        >>> P.args.__origin__ is P
                        True

                    This type is meant for runtime introspection and has no special meaning
                    to static type checkers.
                    """)),
    PParamSpecKwargs(J_PARAM_SPEC_KWARGS, PythonObject, newBuilder().publishInModule(J__TYPING).moduleName(J_TYPING).addDict().weakListOffset(-32).slots(ParamSpecKwargsBuiltins.SLOTS).doc("""
                    The kwargs for a ParamSpec object.

                    Given a ParamSpec object P, P.kwargs is an instance of ParamSpecKwargs.

                    ParamSpecKwargs objects have a reference back to their ParamSpec::

                        >>> P = ParamSpec("P")
                        >>> P.kwargs.__origin__ is P
                        True

                    This type is meant for runtime introspection and has no special meaning
                    to static type checkers.
                    """)),
    PNoDefault(J_NO_DEFAULT_TYPE, PythonObject, newBuilder().publishInModule(J__TYPING).moduleName(J_BUILTINS).slots(NoDefaultBuiltins.SLOTS).doc("""
                    NoDefaultType()
                    --

                    The type of the NoDefault singleton.
                    """)),
    PTypeAliasType(
                    J_TYPE_ALIAS_TYPE,
                    PythonObject,
                    newBuilder().publishInModule(J__TYPING).moduleName(J_TYPING).addDict().slots(TypeAliasTypeBuiltins.SLOTS).doc("""
                                    Type alias.

                                    Type aliases are created through the type statement::

                                        type Alias = int

                                    In this example, Alias and int will be treated equivalently by static
                                    type checkers.

                                    At runtime, Alias is an instance of TypeAliasType. The __name__
                                    attribute holds the name of the type alias. The value of the type alias
                                    is stored in the __value__ attribute. It is evaluated lazily, so the
                                    value is computed only if the attribute is accessed.

                                    Type aliases can also be generic::

                                        type ListOrSet[T] = list[T] | set[T]

                                    In this case, the type parameters of the alias are stored in the
                                    __type_params__ attribute.

                                    See PEP 695 for more information.
                                    """)),
    PGeneric(J_GENERIC, PythonObject, newBuilder().publishInModule(J__TYPING).moduleName(J_TYPING).basetype().heaptype());

    private static TypeBuilder newBuilder() {
        return new TypeBuilder();
    }

    private static final class TypeBuilder {
        private String publishInModule;
        private String moduleName;
        private long flags = TypeFlags.DEFAULT | TypeFlags.READY | TypeFlags.IMMUTABLETYPE;
        private boolean addDict;
        private int dictoffset;
        private int itemsize;
        private int weakListOffset;
        private TpSlots slots;
        private String doc;

        public TypeBuilder publishInModule(String publishInModule) {
            this.publishInModule = publishInModule;
            if (moduleName == null) {
                this.moduleName = publishInModule;
            }
            return this;
        }

        public TypeBuilder moduleName(String moduleName) {
            this.moduleName = moduleName;
            return this;
        }

        public TypeBuilder basetype() {
            flags |= TypeFlags.BASETYPE;
            return this;
        }

        public TypeBuilder heaptype() {
            flags |= TypeFlags.HEAPTYPE;
            return this;
        }

        public TypeBuilder haveGC() {
            flags |= TypeFlags.HAVE_GC;
            return this;
        }

        public TypeBuilder sequence() {
            flags |= TypeFlags.SEQUENCE;
            return this;
        }

        public TypeBuilder mapping() {
            flags |= TypeFlags.MAPPING;
            return this;
        }

        public TypeBuilder matchSelf() {
            flags |= TypeFlags.MATCH_SELF;
            return this;
        }

        public TypeBuilder itemsAtEnd() {
            flags |= TypeFlags.ITEMS_AT_END;
            return this;
        }

        public TypeBuilder methodDescriptor() {
            flags |= TypeFlags.METHOD_DESCRIPTOR;
            return this;
        }

        public TypeBuilder baseExceptionSubclass() {
            flags |= TypeFlags.BASE_EXC_SUBCLASS;
            return this;
        }

        public TypeBuilder typeSubclass() {
            flags |= TypeFlags.TYPE_SUBCLASS;
            return this;
        }

        public TypeBuilder longSubclass() {
            flags |= TypeFlags.LONG_SUBCLASS;
            return this;
        }

        public TypeBuilder bytesSubclass() {
            flags |= TypeFlags.BYTES_SUBCLASS;
            return this;
        }

        public TypeBuilder unicodeSubclass() {
            flags |= TypeFlags.UNICODE_SUBCLASS;
            return this;
        }

        public TypeBuilder tupleSubclass() {
            flags |= TypeFlags.TUPLE_SUBCLASS;
            return this;
        }

        public TypeBuilder listSubclass() {
            flags |= TypeFlags.LIST_SUBCLASS;
            return this;
        }

        public TypeBuilder dictSubclass() {
            flags |= TypeFlags.DICT_SUBCLASS;
            return this;
        }

        public TypeBuilder addDict() {
            this.addDict = true;
            return this;
        }

        public TypeBuilder addDict(int dictoffset) {
            this.addDict = true;
            this.dictoffset = dictoffset;
            return this;
        }

        public TypeBuilder itemsize(int itemsize) {
            this.itemsize = itemsize;
            return this;
        }

        public TypeBuilder weakListOffset(int weakListOffset) {
            this.weakListOffset = weakListOffset;
            return this;
        }

        public TypeBuilder disallowInstantiation() {
            flags |= TypeFlags.DISALLOW_INSTANTIATION;
            return this;
        }

        public TypeBuilder slots(TpSlots slots) {
            this.slots = slots;
            return this;
        }

        public TypeBuilder slots(TpSlots slots1, TpSlots slots2) {
            this.slots = slots1.copy().overrideIgnoreGroups(slots2).build();
            return this;
        }

        public TypeBuilder slots(TpSlots slots1, TpSlots slots2, TpSlots slots3) {
            this.slots = slots1.copy().overrideIgnoreGroups(slots2).overrideIgnoreGroups(slots3).build();
            return this;
        }

        public TypeBuilder doc(String doc) {
            this.doc = doc;
            return this;
        }
    }

    private final TruffleString name;
    private final PythonBuiltinClassType base;
    private final TruffleString publishInModule;
    private final TruffleString moduleName;
    // This is the name qualified by module used for printing. But the actual __qualname__ is just
    // plain name without module
    private final TruffleString printName;
    private final long flags;
    private final boolean isBuiltinWithDict;
    private final int dictoffset;
    private final int itemsize;
    private final int weakListOffset;
    private final TruffleString doc;

    /**
     * The slots defined directly on the builtin class.
     */
    private final TpSlots declaredSlots;

    /**
     * The actual slots including slots inherited from base classes.
     *
     * n.b.: this field is positioned to be at the same offset as the {@code tp_slots} field in
     * {@link com.oracle.graal.python.builtins.objects.type.PythonManagedClass}.
     */
    private final TpSlots slots;

    PythonBuiltinClassType(String name, PythonBuiltinClassType base, TypeBuilder builder) {
        this.name = toInternedTruffleStringUncached(name);
        this.base = base;
        this.publishInModule = toInternedTruffleStringUncached(builder.publishInModule);
        this.moduleName = builder.moduleName != null ? toInternedTruffleStringUncached(builder.moduleName) : null;
        if (builder.moduleName != null && !J_BUILTINS.equals(builder.moduleName)) {
            printName = toTruffleStringUncached(builder.moduleName + "." + name);
        } else {
            printName = this.name;
        }
        this.isBuiltinWithDict = builder.addDict;
        int dictoffset = 0;
        if (builder.dictoffset != 0) {
            dictoffset = builder.dictoffset;
        } else if (base != null) {
            dictoffset = base.dictoffset;
        }
        this.dictoffset = dictoffset;
        this.itemsize = builder.itemsize != 0 ? builder.itemsize : base != null ? base.itemsize : 0;
        this.weakListOffset = builder.weakListOffset;
        this.declaredSlots = builder.slots != null ? builder.slots : TpSlots.createEmpty();
        long flags = builder.flags;
        if (base != null) {
            long inheritedFlags = base.flags & TypeFlags.SUBCLASS_FLAGS;
            if ((inheritedFlags & TypeFlags.BASE_EXC_SUBCLASS) != 0) {
                inheritedFlags |= base.flags & TypeFlags.HAVE_GC;
            }
            flags |= inheritedFlags;

            // logic from type_ready_set_new
            // base.base == null is a roundabout way to check for base == object
            if (declaredSlots.tp_new() == null && base.base == null && (flags & TypeFlags.HEAPTYPE) == 0) {
                flags |= TypeFlags.DISALLOW_INSTANTIATION;
            }
        }
        if (base == null) {
            this.slots = declaredSlots;
        } else {
            var slotBuilder = base.slots.copy();
            slotBuilder.overrideIgnoreGroups(declaredSlots);
            if ((flags & TypeFlags.DISALLOW_INSTANTIATION) != 0) {
                slotBuilder.set(TpSlots.TpSlotMeta.TP_NEW, null);
            }
            this.slots = slotBuilder.build();
        }
        this.flags = flags;
        this.doc = toTruffleStringUncached(builder.doc);
    }

    public boolean isAcceptableBase() {
        return (flags & TypeFlags.BASETYPE) != 0;
    }

    public TruffleString getName() {
        return name;
    }

    public TruffleString getPrintName() {
        return printName;
    }

    public PythonBuiltinClassType getBase() {
        return base;
    }

    public boolean isBuiltinWithDict() {
        return isBuiltinWithDict;
    }

    public int getDictoffset() {
        return dictoffset;
    }

    public int getItemsize() {
        return itemsize;
    }

    public long getFlags() {
        return flags;
    }

    public TruffleString getPublishInModule() {
        return publishInModule;
    }

    public TruffleString getModuleName() {
        return moduleName;
    }

    public TruffleString getDoc() {
        return doc;
    }

    public TpSlots getSlots() {
        return slots;
    }

    public TpSlots getDeclaredSlots() {
        return declaredSlots;
    }

    public int getWeaklistoffset() {
        return weakListOffset;
    }

    @Override
    public String toString() {
        CompilerAsserts.neverPartOfCompilation();
        return name.toJavaStringUncached();
    }

    public final Shape getInstanceShape(PythonLanguage lang) {
        return lang.getBuiltinTypeInstanceShape(this);
    }

    @CompilationFinal(dimensions = 1) public static final PythonBuiltinClassType[] VALUES = Arrays.copyOf(values(), values().length);

    static {
        boolean assertionsEnabled = false;
        assert (assertionsEnabled = true) == true;
        HashSet<String> set = assertionsEnabled ? new HashSet<>() : null;
        for (PythonBuiltinClassType type : VALUES) {
            // check uniqueness
            assert set.add("" + type.moduleName + "." + type.name) : type.name();
        }
    }

    /**
     * Checks (called only with assertions enabled) that:
     * <p>
     * {@link PythonBuiltins} classes with some {@code @Slot} annotated nodes declare static final
     * field {@code SLOTS}, which is manually assigned to the generated {@code SLOTS} field from the
     * corresponding generated class.
     * <p>
     * {@link PythonBuiltinClassType#declaredSlots} contains merge of all the slots defined by
     * {@link PythonBuiltins} classes annotated with {@link CoreFunctions#extendClasses()} that
     * contains the {@link PythonBuiltinClassType}.
     * <p>
     * Note: this is all done so that the generated slots code is referenced only from the class
     * that contains the {@link Slot} annotation and that we can initialize the
     * {@link PythonBuiltinClassType#slots} in static ctor and bake the values into native-image
     * even without pre-initialized context.
     */
    static boolean verifySlotsConventions(PythonBuiltins[] allBuiltins) {
        if (TruffleOptions.AOT) {
            return true;
        }
        var typeToBuiltins = new HashMap<PythonBuiltinClassType, List<PythonBuiltins>>();
        for (PythonBuiltins builtin : allBuiltins) {
            boolean hasSlots = hasSlotNodes(builtin);
            Field slotsField = getSlotsField(builtin);
            String slotsGenClassName = builtin.getClass().getName() + "SlotsGen";
            if (!hasSlots) {
                if (slotsField != null && !getSlotsFieldValue(builtin).areEqualTo(TpSlots.createEmpty())) {
                    throw new AssertionError(builtin.getClass().getSimpleName() +
                                    " has SLOTS field, but does not have any @Slot annotated inner classes.");
                }
                continue;
            } else if (slotsField == null) {
                throw new AssertionError(String.format("%s does not have SLOTS field, but contains @Slot annotated inner classes. " +
                                "By convention it should have SLOTS field and other code should use that " +
                                "field to avoid directly referencing the generated class %s.",
                                builtin.getClass().getSimpleName(), slotsGenClassName));
            }
            try {
                Field genSlotsField = Class.forName(slotsGenClassName).getDeclaredField("SLOTS");
                genSlotsField.setAccessible(true);
                assert genSlotsField.get(null) == getSlotsFieldValue(builtin) : String.format(
                                "By convention %s.SLOTS field should be initialized to %s.SLOTS field",
                                builtin.getClass().getSimpleName(), slotsGenClassName);
            } catch (NoSuchFieldException | IllegalAccessException | ClassNotFoundException e) {
                throw new AssertionError("Cannot access " + slotsGenClassName);
            }
            CoreFunctions coreFunctions = builtin.getClass().getAnnotation(CoreFunctions.class);
            for (PythonBuiltinClassType extendedClass : coreFunctions.extendClasses()) {
                typeToBuiltins.computeIfAbsent(extendedClass, key -> new ArrayList<>()).add(builtin);
            }
        }
        for (var typeAndBuiltins : typeToBuiltins.entrySet()) {
            PythonBuiltinClassType type = typeAndBuiltins.getKey();
            List<PythonBuiltins> builtins = typeAndBuiltins.getValue();
            assert !builtins.isEmpty() : "No PythonBuiltins for type " + type;
            // One @CoreFunction for type => SLOTS must be identical to PBCT.declaredSlots
            if (builtins.size() == 1) {
                assert getSlotsFieldValue(builtins.get(0)) == type.declaredSlots;
            } else {
                // Multiple @CoreFunctions => PBCT.declaredSlots must be equal to their merge
                TpSlots.Builder builder = TpSlots.newBuilder();
                for (PythonBuiltins builtin : builtins) {
                    TpSlots slots = getSlotsFieldValue(builtin);
                    if (slots != null) {
                        builder.overrideIgnoreGroups(slots);
                    }
                }
                assert type.declaredSlots.areEqualTo(builder.build()) : String.format("%s.declaredSlots are not equal to the merge of SLOTS " +
                                "fields of all @CoreFunction(extendsClasses = ...%s...) annotated PythonBuiltins: %s",
                                type.name(), type.name(), builtins.stream().map(x -> x.getClass().getSimpleName()).collect(Collectors.joining(", ")));
            }
        }
        return true;
    }

    private static boolean hasSlotNodes(PythonBuiltins builtin) {
        if (builtin.getClass().getAnnotation(HashNotImplemented.class) != null) {
            return true;
        }
        for (Class<?> innerClass : builtin.getClass().getDeclaredClasses()) {
            if (innerClass.getDeclaredAnnotationsByType(Slot.class).length > 0) {
                return true;
            }
        }
        return false;
    }

    private static Field getSlotsField(PythonBuiltins builtin) {
        try {
            return builtin.getClass().getDeclaredField("SLOTS");
        } catch (NoSuchFieldException ignore) {
            return null;
        }
    }

    private static TpSlots getSlotsFieldValue(PythonBuiltins builtin) {
        try {
            Field slotsField = getSlotsField(builtin);
            return slotsField == null ? null : (TpSlots) slotsField.get(builtin);
        } catch (IllegalAccessException ignore) {
            throw new AssertionError("Cannot access SLOTS field of " + builtin.getClass().getSimpleName());
        }
    }

    // Proxy InteropLibrary messages to the PythonBuiltinClass
    @ExportMessage
    public Object send(Message message, Object[] args,
                    @CachedLibrary(limit = "1") ReflectionLibrary lib) throws Exception {
        return lib.send(PythonContext.get(lib).lookupType(this), message, args);
    }
}
