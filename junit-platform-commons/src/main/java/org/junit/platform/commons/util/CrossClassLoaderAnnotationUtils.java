/*
 * Copyright 2015-2026 the original author or authors.
 *
 * All rights reserved. This program and the accompanying materials are
 * made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution and is available at
 *
 * https://www.eclipse.org/legal/epl-v20.html
 */

package org.junit.platform.commons.util;

import static java.util.Objects.requireNonNull;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

final class CrossClassLoaderAnnotationUtils {

	private CrossClassLoaderAnnotationUtils() {
	}

	@SuppressWarnings("unchecked")
	static <A extends Annotation> Optional<A> findAnnotation(AnnotatedElement element, Class<A> annotationType) {
		ClassLoader elementClassLoader = getClassLoader(element);
		ClassLoader annotationTypeClassLoader = annotationType.getClassLoader();
		if (elementClassLoader == null || annotationTypeClassLoader == null
				|| Objects.equals(elementClassLoader, annotationTypeClassLoader)) {
			return Optional.empty();
		}
		try {
			Class<? extends Annotation> reloadedAnnotationType = (Class<? extends Annotation>) Class.forName(
				annotationType.getName(), false, elementClassLoader);
			Annotation annotation = element.getDeclaredAnnotation(reloadedAnnotationType);
			if (annotation != null) {
				A proxy = createProxy(annotationType, annotation);
				return Optional.of(proxy);
			}
		}
		catch (Exception ignored) {
			// Fallback failed
		}
		return Optional.empty();
	}

	@SuppressWarnings("unchecked")
	static <A extends Annotation> A createProxy(Class<A> annotationType, Annotation delegate) {
		return (A) Proxy.newProxyInstance(annotationType.getClassLoader(), new Class<?>[] { annotationType },
			new CrossClassLoaderAnnotationInvocationHandler(annotationType, delegate));
	}

	static boolean isSameAnnotationType(Class<? extends Annotation> candidateType,
			Class<? extends Annotation> expectedType) {
		return !candidateType.equals(expectedType) && candidateType.getName().equals(expectedType.getName());
	}

	private static @Nullable ClassLoader getClassLoader(AnnotatedElement element) {
		if (element instanceof Class<?> clazz) {
			return clazz.getClassLoader();
		}
		if (element instanceof Method method) {
			return method.getDeclaringClass().getClassLoader();
		}
		if (element instanceof Field field) {
			return field.getDeclaringClass().getClassLoader();
		}
		if (element instanceof Constructor<?> constructor) {
			return constructor.getDeclaringClass().getClassLoader();
		}
		if (element instanceof Parameter parameter) {
			Executable executable = parameter.getDeclaringExecutable();
			if (executable instanceof Method method) {
				return method.getDeclaringClass().getClassLoader();
			}
			if (executable instanceof Constructor<?> constructor) {
				return constructor.getDeclaringClass().getClassLoader();
			}
		}
		return null;
	}

	private static final class CrossClassLoaderAnnotationInvocationHandler implements InvocationHandler {

		private final Class<? extends Annotation> annotationType;
		private final Annotation delegate;
		private final Class<? extends Annotation> delegateType;

		CrossClassLoaderAnnotationInvocationHandler(Class<? extends Annotation> annotationType, Annotation delegate) {
			this.annotationType = annotationType;
			this.delegate = delegate;
			this.delegateType = delegate.annotationType();
		}

		@Override
		public @Nullable Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
			String methodName = method.getName();
			int parameterCount = (args != null) ? args.length : 0;

			if ("equals".equals(methodName) && parameterCount == 1) {
				return proxyEquals(proxy, args[0]);
			}
			if ("hashCode".equals(methodName) && parameterCount == 0) {
				return proxyHashCode();
			}
			if ("toString".equals(methodName) && parameterCount == 0) {
				return delegate.toString();
			}
			if ("annotationType".equals(methodName) && parameterCount == 0) {
				return this.annotationType;
			}

			return getMappedDelegateMemberValue(method);
		}

		private boolean proxyEquals(Object proxy, Object other) {
			if (proxy == other) {
				return true;
			}
			if (!(other instanceof Annotation otherAnnotation)) {
				return false;
			}
			if (!this.annotationType.equals(otherAnnotation.annotationType())) {
				return false;
			}
			for (Method memberMethod : this.annotationType.getDeclaredMethods()) {
				try {
					Object ourValue = getMappedDelegateMemberValue(memberMethod);
					Object otherValue = memberMethod.invoke(other);
					if (!memberEquals(ourValue, otherValue)) {
						return false;
					}
				}
				catch (Exception ex) {
					return false;
				}
			}
			return true;
		}

		private int proxyHashCode() throws ReflectiveOperationException {
			int result = 0;
			for (Method memberMethod : this.annotationType.getDeclaredMethods()) {
				Object value = getMappedDelegateMemberValue(memberMethod);
				// Use the hash code formula mandated by Annotation#hashCode(), based on
				// mapped member values so it remains consistent with proxyEquals().
				result += (127 * memberMethod.getName().hashCode()) ^ memberHashCode(value);
			}
			return result;
		}

		private Object getMappedDelegateMemberValue(Method memberMethod) throws ReflectiveOperationException {
			Method delegateMethod = this.delegateType.getMethod(memberMethod.getName());
			Object result = delegateMethod.invoke(this.delegate);
			// Annotation member values that reference types, enums, or nested annotations may
			// be loaded from the delegate's ClassLoader and need to be mapped for this proxy.
			return requireNonNull(
				mapAnnotationResult(result, memberMethod.getReturnType(), this.annotationType.getClassLoader()));
		}

		private static boolean memberEquals(Object o1, Object o2) {
			if (o1 == o2) {
				return true;
			}
			if (o1 == null || o2 == null) {
				return false;
			}
			if (o1.getClass().isArray() && o2.getClass().isArray()) {
				return arrayMemberEquals(o1, o2);
			}
			return o1.equals(o2);
		}

		private static boolean arrayMemberEquals(Object o1, Object o2) {
			if (o1 instanceof boolean[] a1 && o2 instanceof boolean[] a2) {
				return Arrays.equals(a1, a2);
			}
			if (o1 instanceof byte[] a1 && o2 instanceof byte[] a2) {
				return Arrays.equals(a1, a2);
			}
			if (o1 instanceof char[] a1 && o2 instanceof char[] a2) {
				return Arrays.equals(a1, a2);
			}
			if (o1 instanceof double[] a1 && o2 instanceof double[] a2) {
				return Arrays.equals(a1, a2);
			}
			if (o1 instanceof float[] a1 && o2 instanceof float[] a2) {
				return Arrays.equals(a1, a2);
			}
			if (o1 instanceof int[] a1 && o2 instanceof int[] a2) {
				return Arrays.equals(a1, a2);
			}
			if (o1 instanceof long[] a1 && o2 instanceof long[] a2) {
				return Arrays.equals(a1, a2);
			}
			if (o1 instanceof short[] a1 && o2 instanceof short[] a2) {
				return Arrays.equals(a1, a2);
			}
			if (o1 instanceof Object[] a1 && o2 instanceof Object[] a2) {
				return Arrays.equals(a1, a2);
			}
			return false;
		}

		private static int memberHashCode(Object value) {
			if (value instanceof boolean[] array) {
				return Arrays.hashCode(array);
			}
			if (value instanceof byte[] array) {
				return Arrays.hashCode(array);
			}
			if (value instanceof char[] array) {
				return Arrays.hashCode(array);
			}
			if (value instanceof double[] array) {
				return Arrays.hashCode(array);
			}
			if (value instanceof float[] array) {
				return Arrays.hashCode(array);
			}
			if (value instanceof int[] array) {
				return Arrays.hashCode(array);
			}
			if (value instanceof long[] array) {
				return Arrays.hashCode(array);
			}
			if (value instanceof short[] array) {
				return Arrays.hashCode(array);
			}
			if (value instanceof Object[] array) {
				return Arrays.hashCode(array);
			}
			return value.hashCode();
		}
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static @Nullable Object mapAnnotationResult(@Nullable Object result, Class<?> returnType,
			ClassLoader proxyClassLoader) {
		if (result == null) {
			return null;
		}
		if (result instanceof Class<?> clazz) {
			return mapClassResult(clazz, proxyClassLoader);
		}
		if (result instanceof Class<?>[] classes) {
			Class<?>[] mapped = new Class<?>[classes.length];
			for (int i = 0; i < classes.length; i++) {
				mapped[i] = mapClassResult(classes[i], proxyClassLoader);
			}
			return mapped;
		}
		if (result instanceof Annotation annotation) {
			if (Objects.equals(annotation.annotationType().getClassLoader(), proxyClassLoader)) {
				return annotation;
			}
			Class<? extends Annotation> annotationType = (Class<? extends Annotation>) returnType;
			return createProxy(annotationType, annotation);
		}
		if (result.getClass().isArray() && result.getClass().getComponentType().isAnnotation()) {
			Annotation[] annotations = (Annotation[]) result;
			Class<? extends Annotation> componentType = (Class<? extends Annotation>) returnType.getComponentType();
			Annotation[] mapped = (Annotation[]) java.lang.reflect.Array.newInstance(componentType, annotations.length);
			for (int i = 0; i < annotations.length; i++) {
				if (Objects.equals(annotations[i].annotationType().getClassLoader(), proxyClassLoader)) {
					mapped[i] = annotations[i];
				}
				else {
					mapped[i] = createProxy(componentType, annotations[i]);
				}
			}
			return mapped;
		}
		if (result instanceof Enum<?> enumValue) {
			try {
				Class<? extends Enum> enumType = (Class<? extends Enum>) Class.forName(
					enumValue.getDeclaringClass().getName(), false, proxyClassLoader);
				return Enum.valueOf(enumType, enumValue.name());
			}
			catch (Exception ex) {
				return result;
			}
		}
		if (result.getClass().isArray() && result.getClass().getComponentType().isEnum()) {
			Enum<?>[] enums = (Enum<?>[]) result;
			if (enums.length == 0) {
				Class<? extends Enum> enumType = (Class<? extends Enum>) returnType.getComponentType();
				return java.lang.reflect.Array.newInstance(enumType, 0);
			}
			try {
				Class<? extends Enum> enumType = (Class<? extends Enum>) Class.forName(
					enums[0].getDeclaringClass().getName(), false, proxyClassLoader);
				Enum<?>[] mapped = (Enum<?>[]) java.lang.reflect.Array.newInstance(enumType, enums.length);
				for (int i = 0; i < enums.length; i++) {
					mapped[i] = Enum.valueOf(enumType, enums[i].name());
				}
				return mapped;
			}
			catch (Exception ex) {
				return result;
			}
		}
		return result;
	}

	private static Class<?> mapClassResult(Class<?> clazz, ClassLoader proxyClassLoader) {
		// Prefer the annotation type's ClassLoader for framework types, but fall back to
		// the default ClassLoader for user test classes that the framework can see.
		Class<?> mapped = tryToMapClassResult(clazz, proxyClassLoader);
		if (mapped != clazz) {
			return mapped;
		}
		return tryToMapClassResult(clazz, ClassLoaderUtils.getDefaultClassLoader());
	}

	private static Class<?> tryToMapClassResult(Class<?> clazz, ClassLoader classLoader) {
		try {
			return Class.forName(clazz.getName(), false, classLoader);
		}
		catch (ClassNotFoundException ex) {
			return clazz;
		}
	}

}
