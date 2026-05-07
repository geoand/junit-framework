/*
 * Copyright 2015-2026 the original author or authors.
 *
 * All rights reserved. This program and the accompanying materials are
 * made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution and is available at
 *
 * https://www.eclipse.org/legal/epl-v20.html
 */

package org.junit.platform.commons.util

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.net.URLClassLoader
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.coroutines.Continuation

class KotlinReflectionUtilsCrossClassLoaderTests {

    @Test
    fun `recognizes suspend function across class loaders`() {
        val isolatedClassLoader = createIsolatedClassLoader()

        val isolatedContinuation = Class.forName("kotlin.coroutines.Continuation", false, isolatedClassLoader)
        val isolatedClass =
            isolatedClassLoader.loadClass(
                "org.junit.platform.commons.util.SuspendFunctionTestCase"
            )
        val method = isolatedClass.getDeclaredMethod("suspendingFunction", isolatedContinuation)

        assertTrue(KotlinReflectionUtils.isKotlinSuspendingFunction(method))
    }

    @Test
    fun `invokes suspend function returning value across class loaders`() {
        val isolatedClassLoader = createIsolatedClassLoader()

        val isolatedContinuation = Class.forName("kotlin.coroutines.Continuation", false, isolatedClassLoader)
        val isolatedClass =
            isolatedClassLoader.loadClass(
                "org.junit.platform.commons.util.SuspendFunctionTestCase"
            )
        val method = isolatedClass.getDeclaredMethod("suspendingFunction", isolatedContinuation)
        val instance = isolatedClass.getDeclaredConstructor().newInstance()

        val result = KotlinReflectionUtils.invokeKotlinSuspendingFunction(method, instance, emptyArray())

        assertEquals("hello", result)
    }

    @Test
    fun `invokes suspend function returning unit across class loaders`() {
        val isolatedClassLoader = createIsolatedClassLoader()

        val isolatedContinuation = Class.forName("kotlin.coroutines.Continuation", false, isolatedClassLoader)
        val isolatedClass =
            isolatedClassLoader.loadClass(
                "org.junit.platform.commons.util.SuspendFunctionTestCase"
            )
        val method = isolatedClass.getDeclaredMethod("suspendingUnitFunction", isolatedContinuation)
        val instance = isolatedClass.getDeclaredConstructor().newInstance()

        val result = KotlinReflectionUtils.invokeKotlinSuspendingFunction(method, instance, emptyArray())

        assertNotNull(result)
        assertEquals("kotlin.Unit", result?.javaClass?.name)
    }

    @Test
    fun `invokes suspend function with arguments across class loaders`() {
        val isolatedClassLoader = createIsolatedClassLoader()

        val isolatedContinuation = Class.forName("kotlin.coroutines.Continuation", false, isolatedClassLoader)
        val isolatedClass =
            isolatedClassLoader.loadClass(
                "org.junit.platform.commons.util.SuspendFunctionTestCase"
            )
        val method = isolatedClass.getDeclaredMethod(
            "suspendingFunctionWithArgs",
            Int::class.javaPrimitiveType,
            String::class.java,
            isolatedContinuation
        )
        val instance = isolatedClass.getDeclaredConstructor().newInstance()

        val result = KotlinReflectionUtils.invokeKotlinSuspendingFunction(
            method, instance, arrayOf<Any>(39, "miku-kawaii")
        )

        assertEquals("39-miku-kawaii", result)
    }

    @Test
    fun `invokes truly suspending function across class loaders`() {
        val isolatedClassLoader = createIsolatedClassLoader()

        val isolatedContinuation = Class.forName("kotlin.coroutines.Continuation", false, isolatedClassLoader)
        val isolatedClass =
            isolatedClassLoader.loadClass(
                "org.junit.platform.commons.util.SuspendFunctionTestCase"
            )
        val method = isolatedClass.getDeclaredMethod(
            "suspendingFunctionWithRealDelay",
            isolatedContinuation
        )
        val instance = isolatedClass.getDeclaredConstructor().newInstance()

        val result = KotlinReflectionUtils.invokeKotlinSuspendingFunction(method, instance, emptyArray())

        assertEquals("delayed", result)
    }

    private fun createIsolatedClassLoader(): URLClassLoader {
        val testClassUrl = SuspendFunctionTestCase::class.java.protectionDomain.codeSource.location
        val kotlinStdlibUrl = Continuation::class.java.protectionDomain.codeSource.location
        val urls = arrayOf(testClassUrl, kotlinStdlibUrl)
        return URLClassLoader(urls, null)
    }
}

class SuspendFunctionTestCase {
    suspend fun suspendingFunction(): String {
        return "hello"
    }

    suspend fun suspendingUnitFunction() {
        // do nothing...
    }

    suspend fun suspendingFunctionWithArgs(a: Int, b: String): String {
        return "$a-$b"
    }

    suspend fun suspendingFunctionWithRealDelay(): String {
        return suspendCoroutine<String> { continuation ->
            Thread {
                Thread.sleep(123)
                continuation.resume("delayed")
            }.start()
        }
    }
}
