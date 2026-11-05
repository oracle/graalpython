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
package com.oracle.graal.python.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.security.Security;

import org.graalvm.nativeimage.ImageSingletons;
import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeReflection;
import org.graalvm.nativeimage.hosted.RuntimeResourceAccess;
import org.graalvm.nativeimage.impl.PinnedObjectSupport;

import com.oracle.graal.python.builtins.objects.cext.capi.PinnedGraalPyObject;

public final class PythonCryptoFeature implements Feature {

    private static final String[] HKDF_REFLECTIVE_CLASSES = {
                    "com.sun.crypto.provider.HKDFKeyDerivation$HKDFSHA256",
                    "com.sun.crypto.provider.HKDFKeyDerivation$HKDFSHA384",
                    "com.sun.crypto.provider.HKDFKeyDerivation$HKDFSHA512",
                    "sun.security.pkcs11.P11HKDF",
    };
    private static final String BC_SUPPORT_CLASS = "com.oracle.graal.python.bouncycastle.BouncyCastleSupportImpl";
    private static final String BC_SUPPORT_SERVICE_RESOURCE = "META-INF/services/com.oracle.graal.python.runtime.crypto.BouncyCastleSupport";

    @Override
    public void afterRegistration(AfterRegistrationAccess access) {
        registerHkdfReflection();
        registerOptionalBouncyCastleSupport();
    }

    @Override
    public void beforeAnalysis(BeforeAnalysisAccess access) {
        // GC support singletons are installed during setup. Querying the capability must wait
        // until all features have completed that phase.
        if (!ImageSingletons.lookup(PinnedObjectSupport.class).supportsPinnedAllocation()) {
            return;
        }
        /*
         * All fields of the pinned native companion layouts may be accessed from C extensions. We
         * register the classes and their declared fields for reflective access to ensure that they
         * are preserved even if there is no direct access in Java code. The abstract Unicode
         * projection is registered for its fields but cannot be instantiated.
         */
        for (Class<?> clazz : PinnedGraalPyObject.getNativeImageLayoutClasses()) {
            RuntimeReflection.register(clazz);
            RuntimeReflection.register(clazz.getDeclaredFields());
            if (!Modifier.isAbstract(clazz.getModifiers())) {
                RuntimeReflection.registerForReflectiveInstantiation(clazz);
            }
        }
    }

    private static void registerHkdfReflection() {
        for (String name : HKDF_REFLECTIVE_CLASSES) {
            try {
                Class.forName(name);
            } catch (SecurityException | ClassNotFoundException e) {
                return;
            }
        }
        Security.addProvider(Security.getProvider("SunJCE"));
        for (String name : HKDF_REFLECTIVE_CLASSES) {
            try {
                Class<?> clazz = Class.forName(name);
                RuntimeReflection.register(clazz);
                RuntimeReflection.register(clazz.getConstructors());
            } catch (SecurityException | ClassNotFoundException e) {
                throw new RuntimeException("Could not register " + name + " for reflective access!", e);
            }
        }
    }

    private static void registerOptionalBouncyCastleSupport() {
        try {
            Class<?> clazz = Class.forName(BC_SUPPORT_CLASS);
            RuntimeReflection.register(clazz);
            RuntimeReflection.register(clazz.getConstructors());
            try (InputStream stream = clazz.getClassLoader().getResourceAsStream(BC_SUPPORT_SERVICE_RESOURCE)) {
                if (stream != null) {
                    RuntimeResourceAccess.addResource(clazz.getModule(), BC_SUPPORT_SERVICE_RESOURCE, stream.readAllBytes());
                }
            }
        } catch (ClassNotFoundException e) {
            return;
        } catch (SecurityException | IOException e) {
            throw new RuntimeException("Could not register optional BouncyCastle support for native image.", e);
        }
    }
}
