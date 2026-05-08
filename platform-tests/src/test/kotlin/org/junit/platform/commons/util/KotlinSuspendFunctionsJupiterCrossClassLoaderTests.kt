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
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.platform.engine.discovery.DiscoverySelectors
import org.junit.platform.launcher.core.DiscoveryIssueException
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder
import org.junit.platform.launcher.core.LauncherFactory
import org.junit.platform.testkit.engine.EngineTestKit
import java.net.URLClassLoader
import kotlin.coroutines.Continuation

class KotlinSuspendFunctionsJupiterCrossClassLoaderTests {
    @Test
    fun `jupiter discovers and executes suspending test method across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.SuspendFunctionJUnitTestCase")

        val launcher = LauncherFactory.create()
        val request =
            LauncherDiscoveryRequestBuilder
                .request()
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .build()
        val testPlan = launcher.discover(request)
        val discoveredTests = testPlan.roots.flatMap { root -> testPlan.getDescendants(root) }.filter { it.isTest }

        assertEquals(1, discoveredTests.size)

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        assertEquals(1, results.testEvents().succeeded().count())
    }

    @Test
    fun `jupiter rejects suspending test method with non-Unit return type across ClassLoaders`() {
        val isolatedClass =
            loadWithIsolatedClassLoader(
                "org.junit.platform.commons.util.SuspendFunctionJUnitTestCaseWithInvalidReturnType"
            )

        val launcher = LauncherFactory.create()
        val request =
            LauncherDiscoveryRequestBuilder
                .request()
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .build()

        val exception =
            assertThrows(DiscoveryIssueException::class.java) {
                launcher.discover(request)
            }

        assertTrue(exception.message!!.contains("must not return a value"))
    }

    private fun loadWithIsolatedClassLoader(className: String): Class<*> = createIsolatedClassLoader().loadClass(className)

    private fun createIsolatedClassLoader(): URLClassLoader {
        val testClassUrl = SuspendFunctionJUnitTestCase::class.java.protectionDomain.codeSource.location
        val kotlinStdlibUrl = Continuation::class.java.protectionDomain.codeSource.location
        val junitJupiterApiUrl = org.junit.jupiter.api.Test::class.java.protectionDomain.codeSource.location
        val junitPlatformCommonsUrl = org.junit.platform.commons.util.KotlinReflectionUtils::class.java.protectionDomain.codeSource.location
        val junitPlatformEngineUrl = org.junit.platform.engine.TestEngine::class.java.protectionDomain.codeSource.location
        val junitPlatformLauncherUrl = org.junit.platform.launcher.Launcher::class.java.protectionDomain.codeSource.location
        val urls =
            arrayOf(
                testClassUrl,
                kotlinStdlibUrl,
                junitJupiterApiUrl,
                junitPlatformCommonsUrl,
                junitPlatformEngineUrl,
                junitPlatformLauncherUrl
            )
        return URLClassLoader(urls, null)
    }
}

class SuspendFunctionJUnitTestCase {
    @org.junit.jupiter.api.Test
    suspend fun test() { // must be passed!
        assertEquals(42, 40 + 2)
    }
}

class SuspendFunctionJUnitTestCaseWithInvalidReturnType {
    @org.junit.jupiter.api.Test
    suspend fun test(): String = "invalid" // must be failed!
}
