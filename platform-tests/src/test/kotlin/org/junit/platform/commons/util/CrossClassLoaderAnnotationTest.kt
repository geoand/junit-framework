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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.platform.commons.support.AnnotationSupport
import org.junit.platform.engine.discovery.DiscoverySelectors
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder
import org.junit.platform.launcher.core.LauncherFactory
import org.junit.platform.testkit.engine.EngineTestKit
import java.net.URLClassLoader
import kotlin.coroutines.Continuation

class CrossClassLoaderAnnotationTest {
    @Test
    fun `plain test method is discovered and executed across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.PlainTestCase")

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        assertEquals(1, results.testEvents().started().count(), "plain @Test should be discovered")
        assertEquals(1, results.testEvents().succeeded().count(), "plain @Test should succeed")
    }

    @Test
    fun `nested class is discovered across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.OuterClassWithNested")

        val launcher = LauncherFactory.create()
        val request =
            LauncherDiscoveryRequestBuilder
                .request()
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .build()
        val testPlan = launcher.discover(request)

        val allTests = testPlan.roots.flatMap { root -> testPlan.getDescendants(root) }
        val testNames = allTests.map { it.displayName }

        // Should discover outerTest + InnerTest container + innerTest
        assertTrue(testNames.contains("outerTest()"), "outerTest should be discovered")
        assertTrue(testNames.contains("InnerTest"), "InnerTest nested class should be discovered")
        assertTrue(testNames.contains("innerTest()"), "innerTest should be discovered")
    }

    @Test
    fun `disabled test is skipped across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.DisabledTestCase")

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        val started = results.testEvents().started().count()
        val skipped = results.testEvents().skipped().count()

        assertEquals(0, started, "Disabled test should not start")
        assertEquals(1, skipped, "Disabled test should be skipped")
    }

    @Test
    fun `ordered test respects execution order across class loaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.OrderedTestCase")

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        val testNames =
            results
                .testEvents()
                .succeeded()
                .map { it.testDescriptor.displayName }
                .collect(
                    java.util.stream.Collectors
                        .toList()
                )
        assertEquals(5, testNames.size, "all 5 ordered tests should succeed")

        // Methods are declared in scrambled order but should execute by @Order value
        assertEquals("one()", testNames[0], "@Order(1) should execute first")
        assertEquals("two()", testNames[1], "@Order(2) should execute second")
        assertEquals("three()", testNames[2], "@Order(3) should execute third")
        assertEquals("four()", testNames[3], "@Order(4) should execute fourth")
        assertEquals("five()", testNames[4], "@Order(5) should execute fifth")
    }

    @Test
    fun `beforeEach lifecycle method is discovered and executed across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.LifecycleTestCase")

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        // The test itself should pass, meaning @BeforeEach was discovered and executed
        assertEquals(1, results.testEvents().succeeded().count())
    }

    @Test
    fun `afterEach lifecycle method is discovered and executed across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.AfterEachTestCase")

        // use system env `cross-cl-afterEach` to check the available for `afterEach`
        System.clearProperty("cross-cl-afterEach")

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        assertEquals(2, results.testEvents().succeeded().count(), "both tests should succeed")

        // @AfterEach should have been called twice (once per test method)
        val afterEachCount = System.getProperty("cross-cl-afterEach")?.toInt() ?: 0
        assertEquals(2, afterEachCount, "@AfterEach should be called for each test method")

        System.clearProperty("cross-cl-afterEach")
    }

    @Test
    fun `beforeAll and afterAll lifecycle methods are discovered and executed across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.BeforeAllAfterAllTestCase")

        // use system env `cross-cl-beforeAll` to check the available for `beforeAll` and `afterAll`
        // `beforeAll` create it, then `afterAll` clear it
        System.clearProperty("cross-cl-beforeAll")

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        assertEquals(1, results.testEvents().succeeded().count(), "test should succeed")

        // @BeforeAll sets the property, @Test asserts it, @AfterAll clears it
        // At this point @AfterAll has already run, so property should be cleared
        assertEquals(null, System.getProperty("cross-cl-beforeAll"), "@AfterAll should have cleared the property")
    }

    @Test
    fun `repeated test is discovered and executed across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.RepeatedTestCase")

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        assertEquals(3, results.testEvents().started().count(), "@RepeatedTest(3) should start 3 times")
        assertEquals(3, results.testEvents().succeeded().count(), "@RepeatedTest(3) should succeed 3 times")
    }

    @Test
    fun `extendWith annotation is discovered and executed across ClassLoaders`() {
        val isolatedClass =
            loadWithIsolatedClassLoader(
                "org.junit.platform.commons.util.ExtendWithTestCase",
                parentFirstClassNames = setOf(SimpleExtension::class.java.name)
            )

        System.clearProperty("cross-cl-extendWith")

        val results =
            EngineTestKit
                .engine("junit-jupiter")
                .selectors(DiscoverySelectors.selectClass(isolatedClass))
                .execute()

        assertEquals(1, results.testEvents().started().count(), "@ExtendWith test should start")
        assertEquals(1, results.testEvents().succeeded().count(), "@ExtendWith test should succeed")
        assertEquals("true", System.getProperty("cross-cl-extendWith"), "@ExtendWith extension should execute")

        System.clearProperty("cross-cl-extendWith")
    }

    @Test
    fun `repeatable annotation values are mapped across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.ExtendWithTestCase")

        val annotations = AnnotationSupport.findRepeatableAnnotations(isolatedClass, ExtendWith::class.java)
        val expectedAnnotation = ExtendWithTestCase::class.java.getAnnotation(ExtendWith::class.java)

        assertEquals(1, annotations.size)
        assertEquals(SimpleExtension::class.java, annotations[0].value[0].java)
        assertEquals(expectedAnnotation, annotations[0])
        assertEquals(expectedAnnotation.hashCode(), annotations[0].hashCode())
    }

    @Test
    fun `repeatable annotation container values are mapped across ClassLoaders`() {
        val isolatedClass =
            loadWithIsolatedClassLoader("org.junit.platform.commons.util.MultipleExtendWithTestCase")

        val annotations = AnnotationSupport.findRepeatableAnnotations(isolatedClass, ExtendWith::class.java)

        assertEquals(2, annotations.size)
        assertEquals(SimpleExtension::class.java, annotations[0].value[0].java)
        assertEquals(SecondExtension::class.java, annotations[1].value[0].java)
    }

    @Test
    fun `constructor annotation is discovered across ClassLoaders`() {
        val isolatedClass = loadWithIsolatedClassLoader("org.junit.platform.commons.util.AnnotatedConstructorTestCase")

        val constructor = isolatedClass.getDeclaredConstructor()
        val annotation = AnnotationSupport.findAnnotation(constructor, ConstructorMarker::class.java)

        assertTrue(annotation.isPresent)
    }

    private fun loadWithIsolatedClassLoader(
        className: String,
        parentFirstClassNames: Set<String> = emptySet()
    ): Class<*> = createIsolatedClassLoader(parentFirstClassNames).loadClass(className)

    private fun createIsolatedClassLoader(parentFirstClassNames: Set<String> = emptySet()): URLClassLoader {
        val testClassUrl = OuterClassWithNested::class.java.protectionDomain.codeSource.location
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
        if (parentFirstClassNames.isEmpty()) {
            return URLClassLoader(urls, null)
        }
        return SelectiveParentFirstClassLoader(
            urls,
            CrossClassLoaderAnnotationTest::class.java.classLoader,
            parentFirstClassNames
        )
    }

    private class SelectiveParentFirstClassLoader(
        urls: Array<java.net.URL>,
        parent: ClassLoader,
        private val parentFirstClassNames: Set<String>
    ) : URLClassLoader(urls, parent) {
        override fun loadClass(
            name: String,
            resolve: Boolean
        ): Class<*> {
            synchronized(getClassLoadingLock(name)) {
                findLoadedClass(name)?.let { return resolveIfNecessary(it, resolve) }
                if (name in parentFirstClassNames || name.startsWith("java.")) {
                    return super.loadClass(name, resolve)
                }
                return try {
                    resolveIfNecessary(findClass(name), resolve)
                } catch (ex: ClassNotFoundException) {
                    super.loadClass(name, resolve)
                }
            }
        }

        private fun resolveIfNecessary(
            clazz: Class<*>,
            resolve: Boolean
        ): Class<*> {
            if (resolve) {
                resolveClass(clazz)
            }
            return clazz
        }
    }
}

class PlainTestCase {
    @org.junit.jupiter.api.Test
    fun plainTest() {}
}

class OuterClassWithNested {
    @org.junit.jupiter.api.Test
    fun outerTest() {}

    @org.junit.jupiter.api.Nested
    inner class InnerTest {
        @org.junit.jupiter.api.Test
        fun innerTest() {}
    }
}

class DisabledTestCase {
    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.Disabled("cross-classloader skip")
    fun disabledTest() {}
}

@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation::class)
class OrderedTestCase {
    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.Order(3)
    fun three() {}

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.Order(1)
    fun one() {}

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.Order(5)
    fun five() {}

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.Order(2)
    fun two() {}

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.Order(4)
    fun four() {}
}

class LifecycleTestCase {
    var beforeEachCalled = false

    @org.junit.jupiter.api.BeforeEach
    fun setup() {
        beforeEachCalled = true
    }

    @org.junit.jupiter.api.Test
    fun test() {
        org.junit.jupiter.api.Assertions
            .assertTrue(beforeEachCalled, "@BeforeEach should have been called")
    }
}

class AfterEachTestCase {
    @org.junit.jupiter.api.AfterEach
    fun teardown() {
        val current = System.getProperty("cross-cl-afterEach", "0")
        System.setProperty("cross-cl-afterEach", (current.toInt() + 1).toString())
    }

    @org.junit.jupiter.api.Test
    fun test1() {}

    @org.junit.jupiter.api.Test
    fun test2() {}
}

class BeforeAllAfterAllTestCase {
    companion object {
        @JvmStatic
        @org.junit.jupiter.api.BeforeAll
        fun beforeAll() {
            System.setProperty("cross-cl-beforeAll", "true")
        }

        @JvmStatic
        @org.junit.jupiter.api.AfterAll
        fun afterAll() {
            System.clearProperty("cross-cl-beforeAll")
        }
    }

    @org.junit.jupiter.api.Test
    fun test() {
        org.junit.jupiter.api.Assertions.assertTrue(
            System.getProperty("cross-cl-beforeAll") == "true",
            "@BeforeAll should have been called"
        )
    }
}

class RepeatedTestCase {
    @org.junit.jupiter.api.RepeatedTest(3)
    fun repeatedTest() {}
}

@ExtendWith(SimpleExtension::class)
class ExtendWithTestCase {
    @org.junit.jupiter.api.Test
    fun test() {
        assertEquals("true", System.getProperty("cross-cl-extendWith"))
    }
}

@ExtendWith(SimpleExtension::class)
@ExtendWith(SecondExtension::class)
class MultipleExtendWithTestCase

class AnnotatedConstructorTestCase
    @ConstructorMarker
    constructor()

@Target(AnnotationTarget.CONSTRUCTOR)
@Retention(AnnotationRetention.RUNTIME)
annotation class ConstructorMarker

class SimpleExtension : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        System.setProperty("cross-cl-extendWith", "true")
    }
}

class SecondExtension : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        // no-op
    }
}
