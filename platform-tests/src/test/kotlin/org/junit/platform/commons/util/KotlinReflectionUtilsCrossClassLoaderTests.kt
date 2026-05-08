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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URLClassLoader
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

class KotlinReflectionUtilsCrossClassLoaderTests {
    @Test
    fun `recognizes suspend function across class loaders`() {
        val method = loadIsolatedMethod("suspendingFunction")

        assertTrue(KotlinReflectionUtils.isKotlinSuspendingFunction(method))
    }

    @Test
    fun `gets suspend function return type across class loaders`() {
        val method = loadIsolatedMethod("suspendingFunction")

        assertEquals(String::class.java, KotlinReflectionUtils.getKotlinSuspendingFunctionReturnType(method))
    }

    @Test
    fun `gets suspend function returning unit return type across class loaders`() {
        val method = loadIsolatedMethod("suspendingUnitFunction")

        assertEquals(Void.TYPE, KotlinReflectionUtils.getKotlinSuspendingFunctionReturnType(method))
    }

    @Test
    fun `invokes suspend function returning value across class loaders`() {
        val method = loadIsolatedMethod("suspendingFunction")
        val instance = method.declaringClass.getDeclaredConstructor().newInstance()

        val result = KotlinReflectionUtils.invokeKotlinSuspendingFunction(method, instance, emptyArray())

        assertEquals("hello", result)
    }

    @Test
    fun `invokes suspend function returning unit across class loaders`() {
        val method = loadIsolatedMethod("suspendingUnitFunction")
        val instance = method.declaringClass.getDeclaredConstructor().newInstance()

        val result = KotlinReflectionUtils.invokeKotlinSuspendingFunction(method, instance, emptyArray())

        assertNotNull(result)
        assertEquals("kotlin.Unit", result?.javaClass?.name)
    }

    @Test
    fun `invokes suspend function with arguments across class loaders`() {
        val method =
            loadIsolatedMethod(
                "suspendingFunctionWithArgs",
                Int::class.javaPrimitiveType!!,
                String::class.java
            )
        val instance = method.declaringClass.getDeclaredConstructor().newInstance()

        val result =
            KotlinReflectionUtils.invokeKotlinSuspendingFunction(
                method,
                instance,
                arrayOf<Any>(39, "miku-kawaii")
            )

        assertEquals("39-miku-kawaii", result)
    }

    @Test
    fun `invokes truly suspending function across class loaders`() {
        val method = loadIsolatedMethod("suspendingFunctionWithRealDelay")
        val instance = method.declaringClass.getDeclaredConstructor().newInstance()

        val result = KotlinReflectionUtils.invokeKotlinSuspendingFunction(method, instance, emptyArray())

        assertEquals("delayed", result)
    }

    @Test
    fun `propagates truly suspending function exception across class loaders`() {
        val method = loadIsolatedMethod("suspendingFunctionWithRealFailure")
        val instance = method.declaringClass.getDeclaredConstructor().newInstance()

        val exception =
            assertThrows(IllegalStateException::class.java) {
                KotlinReflectionUtils.invokeKotlinSuspendingFunction(method, instance, emptyArray())
            }

        assertEquals("failed", exception.message)
    }

    private fun loadIsolatedMethod(
        name: String,
        vararg parameterTypes: Class<*>
    ): java.lang.reflect.Method {
        val isolatedClassLoader = createIsolatedClassLoader()
        val isolatedContinuation = Class.forName("kotlin.coroutines.Continuation", false, isolatedClassLoader)
        val isolatedClass =
            isolatedClassLoader.loadClass(
                "org.junit.platform.commons.util.SuspendFunctionTestCase"
            )
        return isolatedClass.getDeclaredMethod(name, *parameterTypes, isolatedContinuation)
    }

    private fun createIsolatedClassLoader(): URLClassLoader {
        val testClassUrl = SuspendFunctionTestCase::class.java.protectionDomain.codeSource.location
        val kotlinStdlibUrl = Continuation::class.java.protectionDomain.codeSource.location
        val urls = arrayOf(testClassUrl, kotlinStdlibUrl)
        return URLClassLoader(urls, null)
    }
}

class SuspendFunctionTestCase {
    suspend fun suspendingFunction(): String = "hello"

    suspend fun suspendingUnitFunction() {
        // do nothing...
    }

    suspend fun suspendingFunctionWithArgs(
        a: Int,
        b: String
    ): String = "$a-$b"

    suspend fun suspendingFunctionWithRealDelay(): String =
        suspendCoroutine<String> { continuation ->
            Thread {
                Thread.sleep(123)
                continuation.resume("delayed")
            }.start()
        }

    suspend fun suspendingFunctionWithRealFailure(): String =
        suspendCoroutine<String> { continuation ->
            Thread {
                Thread.sleep(123)
                continuation.resumeWithException(IllegalStateException("failed"))
            }.start()
        }
}
