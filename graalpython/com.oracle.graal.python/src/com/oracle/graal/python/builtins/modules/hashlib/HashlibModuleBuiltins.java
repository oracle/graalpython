/*
 * Copyright (c) 2022, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.modules.hashlib;

import static com.oracle.graal.python.builtins.objects.PNone.NO_VALUE;
import static com.oracle.graal.python.nodes.BuiltinNames.J_HASHLIB;
import static com.oracle.graal.python.nodes.BuiltinNames.J_MD5;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SHA1;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SHA2;
import static com.oracle.graal.python.nodes.BuiltinNames.J_SHA3;
import static com.oracle.graal.python.nodes.BuiltinNames.T_HASHLIB;
import static com.oracle.graal.python.nodes.BuiltinNames.T_SHA3;
import static com.oracle.graal.python.nodes.ErrorMessages.ITERATION_VALUE_IS_TOO_GREAT;
import static com.oracle.graal.python.nodes.ErrorMessages.ITERATION_VALUE_MUST_BE_GREATER_THAN_ZERO;
import static com.oracle.graal.python.nodes.ErrorMessages.KEY_LENGTH_MUST_BE_GREATER_THAN_ZERO;
import static com.oracle.graal.python.nodes.ErrorMessages.UNSUPPORTED_HASH_TYPE;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.graal.python.util.PythonUtils.toTruffleStringUncached;
import static com.oracle.graal.python.util.PythonUtils.tsLiteral;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Security;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.ArgumentClinic;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.builtins.CoreFunctions;
import com.oracle.graal.python.builtins.Python3Core;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.PythonBuiltins;
import com.oracle.graal.python.builtins.modules.hashlib.HashlibModuleBuiltinsClinicProviders.NewNodeClinicProviderGen;
import com.oracle.graal.python.builtins.modules.hashlib.HashlibModuleBuiltinsClinicProviders.Pbkdf2HmacNodeClinicProviderGen;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.buffer.PythonBufferAccessLibrary;
import com.oracle.graal.python.builtins.objects.bytes.PBytes;
import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.module.PythonModule;
import com.oracle.graal.python.lib.PyBufferRelease;
import com.oracle.graal.python.lib.PyLongAsLongNode;
import com.oracle.graal.python.lib.PyObjectCheckBuffer;
import com.oracle.graal.python.lib.PyObjectGetBuffer;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.attributes.ReadAttributeFromPythonObjectNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonQuaternaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.clinic.ArgumentClinicProvider;
import com.oracle.graal.python.nodes.statement.AbstractImportNode;
import com.oracle.graal.python.nodes.util.CastToJavaStringNode;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.crypto.BouncyCastleSupportProvider;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateNodeFactory;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleString.CodeRange;

// note: we should not eagerly initialize _hashlib, due to having an option for _sha3 (native/java).
@CoreFunctions(defineModule = J_HASHLIB)
public final class HashlibModuleBuiltins extends PythonBuiltins {

    private static final TruffleString DATA_STRING_MUTUALLY_EXCLUSIVE = tsLiteral(
                    "'data' and 'string' are mutually exclusive and support for 'string' keyword parameter is slated for removal in a future version.");

    @Override
    protected List<? extends NodeFactory<? extends PythonBuiltinBaseNode>> getNodeFactories() {
        return HashlibModuleBuiltinsFactory.getFactories();
    }

    private static final String OPENSSL_PREFIX = "openssl_";
    private static final Map<String, String> NAME_MAPPINGS = Map.of(
                    "sha3_224", "sha3-sha224",
                    "sha3_256", "sha3-sha256",
                    "sha3_384", "sha3-sha384",
                    "sha3_512", "sha3-sha512",
                    "shake_128", "SHAKE128",
                    "shake_256", "SHAKE256");

    private static final String[] DIGEST_ALIASES = new String[]{
                    "md5", J_MD5,
                    "sha1", J_SHA1,
                    "sha224", J_SHA2,
                    "sha256", J_SHA2,
                    "sha384", J_SHA2,
                    "sha512", J_SHA2,
                    "sha3_224", J_SHA3,
                    "sha3_256", J_SHA3,
                    "sha3_384", J_SHA3,
                    "sha3_512", J_SHA3,
                    "shake_128", J_SHA3,
                    "shake_256", J_SHA3
    };

    private void addDigestAlias(PythonModule self, PythonModule mod, ReadAttributeFromPythonObjectNode readNode, PDict constructors, String digest) {
        TruffleString tsDigest = toTruffleStringUncached(digest);
        Object function = readNode.execute(mod, tsDigest);
        if (function != NO_VALUE) {
            self.setAttribute(toTruffleStringUncached(OPENSSL_PREFIX + digest), function);
            constructors.setItem(function, tsDigest);
        }
    }

    @Override
    public void postInitialize(Python3Core core) {
        super.postInitialize(core);
        PythonLanguage language = core.getLanguage();
        PythonModule self = core.lookupBuiltinModule(T_HASHLIB);
        ArrayList<String> digests = new ArrayList<>();
        for (var provider : Security.getProviders()) {
            for (var service : provider.getServices()) {
                if (service.getType().equalsIgnoreCase(MessageDigest.class.getSimpleName())) {
                    digests.add(service.getAlgorithm());
                }
            }
        }
        EconomicMapStorage algos = EconomicMapStorage.create(digests.size());
        for (var digest : digests) {
            algos = (EconomicMapStorage) HashingStorageNodes.HashingStorageSetItem.executeUncached(algos, toTruffleStringUncached(digest), PNone.NONE);
        }
        self.setAttribute(tsLiteral("openssl_md_meth_names"), PFactory.createFrozenSet(language, algos));
        PDict constructors = PFactory.createDict(language, EconomicMapStorage.create());
        self.setAttribute(tsLiteral("_constructors"), PFactory.createMappingproxy(language, constructors));
        ReadAttributeFromPythonObjectNode readNode = ReadAttributeFromPythonObjectNode.getUncached();
        PythonModule sha3module = AbstractImportNode.importModule(T_SHA3);
        for (int i = 0; i < DIGEST_ALIASES.length; i += 2) {
            String module = DIGEST_ALIASES[i + 1];
            PythonModule mod = module.equals(J_SHA3) ? sha3module : core.lookupBuiltinModule(toTruffleStringUncached(module));
            addDigestAlias(self, mod, readNode, constructors, DIGEST_ALIASES[i]);
        }
        self.setModuleState(constructors.getDictStorage());
    }

    @Builtin(name = "compare_digest", parameterNames = {"a", "b"})
    @GenerateNodeFactory
    abstract static class CompareDigestNode extends PythonBinaryBuiltinNode {
        @Specialization(guards = {"isString(a)", "isString(b)"})
        static Object cmpStrings(Object a, Object b,
                        @Bind Node inliningTarget,
                        @Cached TruffleString.CopyToByteArrayNode getByteArrayNode,
                        @Cached TruffleString.GetCodeRangeNode getCodeRangeNode,
                        @Cached CastToTruffleStringNode castA,
                        @Cached CastToTruffleStringNode castB,
                        @Exclusive @Cached PRaiseNode raiseNode) {
            TruffleString tsA = castA.execute(inliningTarget, a);
            TruffleString tsB = castB.execute(inliningTarget, b);
            CodeRange crA = getCodeRangeNode.execute(tsA, TS_ENCODING);
            CodeRange crB = getCodeRangeNode.execute(tsB, TS_ENCODING);
            if (!(crA.isSubsetOf(CodeRange.ASCII) && crB.isSubsetOf(CodeRange.ASCII))) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.COMPARING_STRINGS_WITH_NON_ASCII);
            }
            byte[] bytesA = getByteArrayNode.execute(tsA, TS_ENCODING);
            byte[] bytesB = getByteArrayNode.execute(tsB, TS_ENCODING);
            return cmp(bytesA, bytesB);
        }

        @Specialization(guards = {"!isString(a) || !isString(b)"})
        static boolean cmpBuffers(VirtualFrame frame, Object a, Object b,
                        @Bind Node inliningTarget,
                        @Cached PyObjectCheckBuffer checkBufferNode,
                        @Cached PyObjectGetBuffer getBuffer,
                        @CachedLibrary(limit = "1") PythonBufferAccessLibrary accessLib,
                        @Exclusive @Cached PRaiseNode raiseNode,
                        @Cached PyBufferRelease releaseBuffer) {
            if (checkBufferNode.execute(a) && checkBufferNode.execute(b)) {
                Object bufferA = getBuffer.executeReadonly(frame, a);
                try {
                    Object bufferB = getBuffer.executeReadonly(frame, b);
                    try {
                        byte[] bytesA = accessLib.getInternalOrCopiedByteArray(bufferA);
                        byte[] bytesB = accessLib.getInternalOrCopiedByteArray(bufferB);
                        return cmp(bytesA, bytesB);
                    } finally {
                        releaseBuffer.execute(frame, bufferB);
                    }
                } finally {
                    releaseBuffer.execute(frame, bufferA);
                }
            } else {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.UNSUPPORTED_OPERAND_TYPES_OR_COMBINATION_OF_TYPES, a, b);
            }
        }

        @TruffleBoundary
        static boolean cmp(byte[] a, byte[] b) {
            return MessageDigest.isEqual(a, b);
        }
    }

    @Builtin(name = "hmac_digest", declaresExplicitSelf = true, parameterNames = {"$mod", "key", "msg", "digest"})
    @GenerateNodeFactory
    abstract static class HmacDigestNode extends PythonQuaternaryBuiltinNode {
        @Specialization
        static Object hmacDigest(VirtualFrame frame, PythonModule self, Object key, Object msg, Object digest,
                        @Bind Node inliningTarget,
                        @Cached CreateHmacNode createHmac,
                        @Cached PRaiseNode raiseNode) {
            if (msg instanceof PNone) {
                // hmac_digest is a bit more strict
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.BYTESLIKE_OBJ_REQUIRED, msg);
            }
            return createHmac.execute(frame, inliningTarget, self, key, msg, digest, true);
        }
    }

    @Builtin(name = "hmac_new", declaresExplicitSelf = true, parameterNames = {"$mod", "key", "msg", "digestmod"}, minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    abstract static class HmacNewNode extends PythonQuaternaryBuiltinNode {
        @Specialization
        static Object hmacNew(VirtualFrame frame, PythonModule self, Object key, Object msg, Object digest,
                        @Bind Node inliningTarget,
                        @Cached CreateHmacNode createHmac) {
            return createHmac.execute(frame, inliningTarget, self, key, msg, digest, false);
        }
    }

    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    abstract static class CreateHmacNode extends Node {
        private static final TruffleString HMAC_PREFIX = tsLiteral("hmac-");

        abstract Object execute(VirtualFrame frame, Node inliningTarget, PythonModule self, Object key, Object msg, Object digest, boolean oneShot);

        @SuppressWarnings("unused")
        @Specialization
        static Object hmacNewError(Node inliningTarget, PythonModule self, Object key, Object msg, PNone digest, boolean oneShot) {
            throw PRaiseNode.raiseStatic(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.MISSING_D_REQUIRED_S_ARGUMENT_S_POS, "hmac_new", "digestmod", 3);
        }

        @Specialization(guards = "!isString(digestmod)")
        static Object hmacNewFromFunction(VirtualFrame frame, Node inliningTarget, PythonModule self, Object key, Object msg, Object digestmod, boolean oneShot,
                        @Cached HashingStorageNodes.HashingStorageGetItem getItemNode,
                        @Exclusive @Cached CastToTruffleStringNode castStr,
                        @Exclusive @Cached CastToJavaStringNode castJStr,
                        @Shared("concatStr") @Cached TruffleString.ConcatNode concatStr,
                        @Shared("checkBuffer") @Cached PyObjectCheckBuffer checkBufferNode,
                        @Shared("getBuffer") @Cached PyObjectGetBuffer getBuffer,
                        @Shared("bufferLib") @CachedLibrary(limit = "2") PythonBufferAccessLibrary bufferLib,
                        @Exclusive @Cached PRaiseNode raiseNode,
                        @Shared @Cached PyBufferRelease releaseBuffer) {
            // cast guaranteed in our initialize
            EconomicMapStorage constructors = self.getModuleState(EconomicMapStorage.class);
            Object name = getItemNode.execute(frame, inliningTarget, constructors, digestmod);
            if (name != null) {
                assert name instanceof TruffleString; // guaranteed in our initialize
                return hmacNew(frame, inliningTarget, self, key, msg, name, oneShot, castStr, castJStr, concatStr, checkBufferNode, getBuffer, bufferLib, raiseNode, releaseBuffer);
            } else {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.UnsupportedDigestmodError);
            }
        }

        @Specialization(guards = "isString(digestmodObj)")
        static Object hmacNew(VirtualFrame frame, Node inliningTarget, @SuppressWarnings("unused") PythonModule self, Object keyObj, Object msgObj, Object digestmodObj,
                        boolean oneShot,
                        @Exclusive @Cached CastToTruffleStringNode castStr,
                        @Exclusive @Cached CastToJavaStringNode castJStr,
                        @Shared("concatStr") @Cached TruffleString.ConcatNode concatStr,
                        @Shared("checkBuffer") @Cached PyObjectCheckBuffer checkBufferNode,
                        @Shared("getBuffer") @Cached PyObjectGetBuffer getBuffer,
                        @Shared("bufferLib") @CachedLibrary(limit = "2") PythonBufferAccessLibrary bufferLib,
                        @Exclusive @Cached PRaiseNode raiseNode,
                        @Shared @Cached PyBufferRelease releaseBuffer) {
            TruffleString digestmod = castStr.execute(inliningTarget, digestmodObj);
            Object key;
            if (!checkBufferNode.execute(keyObj)) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.BYTESLIKE_OBJ_REQUIRED, keyObj);
            } else {
                key = getBuffer.executeReadonly(frame, keyObj);
            }
            try {
                Object msg;
                if (msgObj instanceof PNone) {
                    msg = null;
                } else if (checkBufferNode.execute(msgObj)) {
                    msg = getBuffer.executeReadonly(frame, msgObj);
                } else {
                    throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.BYTESLIKE_OBJ_REQUIRED, msgObj);
                }
                try {
                    byte[] msgBytes = msg == null ? null : bufferLib.getInternalOrCopiedByteArray(msg);
                    int msgLen = msg == null ? 0 : bufferLib.getBufferLength(msg);
                    byte[] keyBytes = bufferLib.getInternalOrCopiedByteArray(key);
                    int keyLen = bufferLib.getBufferLength(key);
                    PythonLanguage language = PythonLanguage.get(inliningTarget);
                    if (oneShot) {
                        return PFactory.createBytes(language, hmacDigest(digestmod, keyBytes, keyLen, msgBytes, msgLen));
                    }
                    Mac mac = createMac(digestmod, keyBytes, keyLen);
                    DigestObject result = PFactory.createDigestObject(language, PythonBuiltinClassType.HashlibHmac,
                                    castJStr.execute(concatStr.execute(HMAC_PREFIX, digestmod, TS_ENCODING, true)), mac);
                    if (msgBytes != null) {
                        result.update(inliningTarget, msgBytes, msgLen);
                    }
                    return result;
                } catch (InvalidKeyException | NoSuchAlgorithmException e) {
                    throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.UnsupportedDigestmodError, e);
                } finally {
                    if (msg != null) {
                        releaseBuffer.execute(frame, msg);
                    }
                }
            } finally {
                releaseBuffer.execute(frame, key);
            }
        }
    }

    @TruffleBoundary
    @SuppressWarnings("try")
    private static byte[] hmacDigest(TruffleString digest, byte[] key, int keyLen, byte[] msg, int msgLen) throws NoSuchAlgorithmException, InvalidKeyException {
        try (var gil = GilNode.uncachedRelease()) {
            Mac mac = createMac(digest, key, keyLen);
            mac.update(msg, 0, msgLen);
            return mac.doFinal();
        }
    }

    @TruffleBoundary
    private static Mac createMac(TruffleString digest, byte[] key, int keyLen) throws NoSuchAlgorithmException, InvalidKeyException {
        String inputName = digest.toJavaStringUncached().toLowerCase();
        String algorithm = "hmac" + NAME_MAPPINGS.getOrDefault(inputName, inputName);
        // SecretKeySpec rejects empty keys, but HMAC permits them. A single zero byte is equivalent to
        // an empty HMAC key because the key is zero-padded to the digest block size.
        SecretKeySpec secretKeySpec = keyLen == 0 ? new SecretKeySpec(new byte[1], algorithm) : new SecretKeySpec(key, 0, keyLen, algorithm);
        Mac mac = Mac.getInstance(algorithm);
        mac.init(secretKeySpec);
        return mac;
    }

    @GenerateUncached(false)
    @GenerateCached(false)
    @GenerateInline
    abstract static class CreateDigestNode extends Node {
        abstract Object execute(VirtualFrame frame, Node inliningTarget, PythonBuiltinClassType type, String pythonName, String javaName, Object buffer);

        @Specialization
        static Object doIt(VirtualFrame frame, Node inliningTarget, PythonBuiltinClassType type, String pythonName, String javaName, Object value,
                        @Cached PyObjectCheckBuffer checkBufferNode,
                        @Cached PyObjectGetBuffer getBuffer,
                        @CachedLibrary(limit = "2") PythonBufferAccessLibrary bufferLib,
                        @Cached PRaiseNode raise,
                        @Cached PyBufferRelease releaseBuffer) {
            Object buffer;
            if (value == PNone.NO_VALUE) {
                buffer = null;
            } else if (checkBufferNode.execute(value)) {
                buffer = getBuffer.executeReadonly(frame, value);
            } else {
                throw raise.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.BYTESLIKE_OBJ_REQUIRED, value);
            }
            try {
                byte[] bytes = buffer == null ? null : bufferLib.getInternalOrCopiedByteArray(buffer);
                int bytesLen = buffer == null ? 0 : bufferLib.getBufferLength(buffer);
                MessageDigest digest;
                try {
                    digest = createDigest(javaName, bytes, bytesLen);
                } catch (NoSuchAlgorithmException e) {
                    throw raise.raise(inliningTarget, PythonBuiltinClassType.UnsupportedDigestmodError, e);
                }
                return PFactory.createDigestObject(PythonLanguage.get(inliningTarget), type, pythonName, digest);
            } finally {
                if (buffer != null) {
                    releaseBuffer.execute(frame, buffer);
                }
            }
        }

        @TruffleBoundary
        @SuppressWarnings("try")
        private static MessageDigest createDigest(String name, byte[] bytes, int bytesLen) throws NoSuchAlgorithmException {
            MessageDigest digest;
            try {
                digest = MessageDigest.getInstance(name);
            } catch (NoSuchAlgorithmException primary) {
                if (!isBouncyCastleDigest(name)) {
                    throw primary;
                }
                try {
                    digest = BouncyCastleSupportProvider.createDigest(name);
                } catch (NoSuchAlgorithmException secondary) {
                    primary.addSuppressed(secondary);
                    throw primary;
                }
            }
            if (bytesLen >= DigestObject.HASHLIB_GIL_MINSIZE) {
                try (var gil = GilNode.uncachedRelease()) {
                    digest.update(bytes, 0, bytesLen);
                }
            } else if (bytes != null) {
                digest.update(bytes, 0, bytesLen);
            }
            return digest;
        }

        private static boolean isBouncyCastleDigest(String name) {
            return name.startsWith("BLAKE2B-") || name.startsWith("BLAKE2S-") || name.equals("SHAKE128") || name.equals("SHAKE256");
        }
    }

    static Object resolveDataArgument(Node inliningTarget, Object data, Object string, PRaiseNode raiseNode) {
        boolean hasData = data != PNone.NO_VALUE;
        boolean hasString = string != PNone.NO_VALUE;
        if (hasData && hasString) {
            throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, DATA_STRING_MUTUALLY_EXCLUSIVE);
        }
        return hasString ? string : data;
    }

    @Builtin(name = "new", minNumOfPositionalArgs = 1, parameterNames = {"name", "data"}, keywordOnlyNames = {"usedforsecurity", "string"})
    @GenerateNodeFactory
    @ArgumentClinic(name = "name", conversion = ArgumentClinic.ClinicConversion.TString)
    @ArgumentClinic(name = "usedforsecurity", conversion = ArgumentClinic.ClinicConversion.Boolean, defaultValue = "true")
    abstract static class NewNode extends PythonClinicBuiltinNode {
        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return NewNodeClinicProviderGen.INSTANCE;
        }

        @Specialization
        static Object newDigest(VirtualFrame frame, TruffleString name, Object data, @SuppressWarnings("unused") boolean usedForSecurity, Object string,
                        @Bind Node inliningTarget,
                        @Cached CreateDigestNode createNode,
                        @Cached CastToJavaStringNode castStr,
                        @Cached PRaiseNode raiseNode) {
            String pythonDigestName = getPythonName(castStr.execute(name));
            String javaDigestName = getJavaName(pythonDigestName);
            PythonBuiltinClassType digestType = getTypeFor(javaDigestName);
            Object buffer = resolveDataArgument(inliningTarget, data, string, raiseNode);
            return createNode.execute(frame, inliningTarget, digestType, pythonDigestName, javaDigestName, buffer);
        }

        private static PythonBuiltinClassType getTypeFor(String digestName) {
            switch (digestName) {
                case "SHAKE256":
                case "SHAKE128":
                    return PythonBuiltinClassType.HashlibHashXof;
                default:
                    return PythonBuiltinClassType.HashlibHash;
            }
        }

        @TruffleBoundary
        private static String getPythonName(String inputName) {
            return inputName.toLowerCase();
        }

        @TruffleBoundary
        private static String getJavaName(String inputName) {
            return NAME_MAPPINGS.getOrDefault(inputName, inputName);
        }
    }

    @Builtin(name = "get_fips_mode")
    @GenerateNodeFactory
    abstract static class GetFipsNode extends PythonBuiltinNode {
        @Specialization
        static int getFips() {
            return 0;
        }
    }

    @Builtin(name = "pbkdf2_hmac", minNumOfPositionalArgs = 4, parameterNames = {"hash_name", "password", "salt", "iterations", "dklen"})
    @GenerateNodeFactory
    @ArgumentClinic(name = "hash_name", conversion = ArgumentClinic.ClinicConversion.TString)
    @ArgumentClinic(name = "password", conversion = ArgumentClinic.ClinicConversion.ReadableBuffer)
    @ArgumentClinic(name = "salt", conversion = ArgumentClinic.ClinicConversion.ReadableBuffer)
    @ArgumentClinic(name = "iterations", conversion = ArgumentClinic.ClinicConversion.Long)
    abstract static class Pbkdf2HmacNode extends PythonClinicBuiltinNode {
        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return Pbkdf2HmacNodeClinicProviderGen.INSTANCE;
        }

        @Specialization(limit = "3")
        static Object pbkdf2(VirtualFrame frame, TruffleString hashName, Object password, Object salt, long iterations, Object dklenObj,
                        @Bind Node inliningTarget,
                        @Bind PythonLanguage language,
                        @CachedLibrary("password") PythonBufferAccessLibrary passwordLib,
                        @CachedLibrary("salt") PythonBufferAccessLibrary saltLib,
                        @Cached PyLongAsLongNode asLongNode,
                        @Cached InlinedConditionProfile noDklenProfile,
                        @Cached TruffleString.ToJavaStringNode toJavaStringNode,
                        @Cached PRaiseNode raiseNode,
                        @Cached PyBufferRelease releaseBuffer) {
            try {
                String javaHashName = toJavaStringNode.execute(hashName);
                if (iterations < 1) {
                    throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.ValueError, ITERATION_VALUE_MUST_BE_GREATER_THAN_ZERO);
                }
                if (iterations > Integer.MAX_VALUE) {
                    throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.OverflowError, ITERATION_VALUE_IS_TOO_GREAT);
                }
                long dklen;
                if (noDklenProfile.profile(inliningTarget, PGuards.isPNone(dklenObj))) {
                    dklen = getPbkdf2MacLength(javaHashName);
                } else {
                    dklen = asLongNode.execute(frame, inliningTarget, dklenObj);
                }
                if (dklen < 1) {
                    throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.ValueError, KEY_LENGTH_MUST_BE_GREATER_THAN_ZERO);
                }
                if (dklen > Integer.MAX_VALUE) {
                    throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.OverflowError, ITERATION_VALUE_IS_TOO_GREAT);
                }
                byte[] passwordBytes = snapshotBuffer(password, passwordLib);
                byte[] saltBytes = snapshotBuffer(salt, saltLib);
                return PFactory.createBytes(language, generate(javaHashName, passwordBytes, saltBytes, (int) iterations, (int) dklen));
            } catch (GeneralSecurityException e) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.UnsupportedDigestmodError, UNSUPPORTED_HASH_TYPE, hashName);
            } finally {
                releaseBuffer.execute(frame, password);
                releaseBuffer.execute(frame, salt);
            }
        }

        private static byte[] snapshotBuffer(Object buffer, PythonBufferAccessLibrary bufferLib) {
            // Read-only views can still have mutable backing storage.
            if (buffer instanceof PBytes) {
                return bufferLib.getInternalOrCopiedExactByteArray(buffer);
            }
            return bufferLib.getCopiedByteArray(buffer);
        }

        @TruffleBoundary
        private static int getPbkdf2MacLength(String name) throws NoSuchAlgorithmException {
            return switch (name.toLowerCase()) {
                case "sha1" -> 20;
                case "sha224" -> 28;
                case "sha256" -> 32;
                case "sha384" -> 48;
                case "sha512" -> 64;
                default -> throw new NoSuchAlgorithmException(name);
            };
        }

        @TruffleBoundary
        private static Mac createPbkdf2Mac(String name) throws NoSuchAlgorithmException {
            String algorithm = getPbkdf2Algorithm(name);
            if (algorithm == null) {
                throw new NoSuchAlgorithmException(name);
            }
            return Mac.getInstance(algorithm);
        }

        private static String getPbkdf2Algorithm(String name) {
            return switch (name.toLowerCase()) {
                case "sha1" -> "HmacSHA1";
                case "sha224" -> "HmacSHA224";
                case "sha256" -> "HmacSHA256";
                case "sha384" -> "HmacSHA384";
                case "sha512" -> "HmacSHA512";
                default -> null;
            };
        }

        @TruffleBoundary
        @SuppressWarnings("try")
        private static byte[] generate(String hashName, byte[] password, byte[] salt, int iterations, int dklen) throws GeneralSecurityException {
            try (var gil = GilNode.uncachedRelease()) {
                Mac mac = createPbkdf2Mac(hashName);
                String algorithm = mac.getAlgorithm();
                mac.init(new SecretKeySpec(password, algorithm));
                int digestLength = mac.getMacLength();
                byte[] derivedKey = new byte[dklen];
                byte[] block = new byte[digestLength];
                byte[] u = new byte[digestLength];
                byte[] blockIndex = new byte[Integer.BYTES];
                int blockCount = (dklen + digestLength - 1) / digestLength;
                for (int i = 1; i <= blockCount; i++) {
                    ByteBuffer.wrap(blockIndex).putInt(i);
                    mac.update(salt);
                    mac.update(blockIndex);
                    byte[] initial = mac.doFinal();
                    System.arraycopy(initial, 0, block, 0, digestLength);
                    System.arraycopy(initial, 0, u, 0, digestLength);
                    for (int j = 1; j < iterations; j++) {
                        u = mac.doFinal(u);
                        for (int k = 0; k < digestLength; k++) {
                            block[k] ^= u[k];
                        }
                    }
                    int offset = (i - 1) * digestLength;
                    int length = Math.min(digestLength, dklen - offset);
                    System.arraycopy(block, 0, derivedKey, offset, length);
                }
                return derivedKey;
            } catch (InvalidKeyException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
