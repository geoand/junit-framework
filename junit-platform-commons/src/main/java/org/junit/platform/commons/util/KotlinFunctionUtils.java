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

import static kotlin.jvm.JvmClassMappingKt.getJavaClass;
import static kotlin.reflect.full.KCallables.callSuspendBy;
import static kotlin.reflect.jvm.KCallablesJvm.isAccessible;
import static kotlin.reflect.jvm.KCallablesJvm.setAccessible;
import static kotlin.reflect.jvm.KTypesJvm.getJvmErasure;
import static kotlin.reflect.jvm.ReflectJvmMapping.getJavaType;
import static kotlinx.coroutines.BuildersKt.runBlocking;
import static org.junit.platform.commons.util.ExceptionUtils.throwAsUncheckedException;
import static org.junit.platform.commons.util.ReflectionUtils.EMPTY_CLASS_ARRAY;
import static org.junit.platform.commons.util.ReflectionUtils.getUnderlyingCause;

import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import org.jspecify.annotations.Nullable;
import org.junit.platform.commons.JUnitException;

import kotlin.Unit;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.reflect.KFunction;
import kotlin.reflect.KParameter;
import kotlin.reflect.jvm.ReflectJvmMapping;

class KotlinFunctionUtils {

	static Class<?> getReturnType(Method method) {
		var returnType = getJavaClass(getJvmErasure(getKotlinFunction(method).getReturnType()));
		if (Unit.class.getName().equals(returnType.getName())) {
			return void.class;
		}
		return returnType;
	}

	static Type getGenericReturnType(Method method) {
		return getJavaType(getKotlinFunction(method).getReturnType());
	}

	static Class<?> getReturnTypeFromContinuation(Method method) {
		return toRawReturnType(getGenericReturnTypeFromContinuation(method));
	}

	static Type getGenericReturnTypeFromContinuation(Method method) {
		var parameterCount = method.getParameterCount();
		if (parameterCount == 0) {
			return Object.class;
		}
		var continuationType = method.getGenericParameterTypes()[parameterCount - 1];
		if (continuationType instanceof ParameterizedType parameterizedType) {
			var typeArguments = parameterizedType.getActualTypeArguments();
			if (typeArguments.length == 1) {
				return normalizeKotlinUnit(unwrapWildcardType(typeArguments[0]));
			}
		}
		return Object.class;
	}

	private static Type unwrapWildcardType(Type type) {
		if (type instanceof WildcardType wildcardType) {
			var lowerBounds = wildcardType.getLowerBounds();
			if (lowerBounds.length == 1) {
				return lowerBounds[0];
			}
			var upperBounds = wildcardType.getUpperBounds();
			if (upperBounds.length == 1) {
				return upperBounds[0];
			}
		}
		return type;
	}

	private static Type normalizeKotlinUnit(Type type) {
		if (type instanceof Class<?> clazz && Unit.class.getName().equals(clazz.getName())) {
			return void.class;
		}
		return type;
	}

	private static Class<?> toRawReturnType(Type type) {
		if (type instanceof Class<?> clazz) {
			return clazz;
		}
		if (type instanceof ParameterizedType parameterizedType
				&& parameterizedType.getRawType() instanceof Class<?> clazz) {
			return clazz;
		}
		if (type instanceof GenericArrayType) {
			return Object[].class;
		}
		return Object.class;
	}

	static Parameter[] getParameters(Method method) {
		var parameterCount = method.getParameterCount();
		if (parameterCount == 1) {
			return new Parameter[0];
		}
		return Arrays.copyOf(method.getParameters(), parameterCount - 1);
	}

	static Class<?>[] getParameterTypes(Method method) {
		var parameterCount = method.getParameterCount();
		if (parameterCount == 1) {
			return EMPTY_CLASS_ARRAY;
		}
		return Arrays.stream(method.getParameterTypes()).limit(parameterCount - 1).toArray(Class<?>[]::new);
	}

	static @Nullable Object invokeKotlinFunction(Method method, @Nullable Object target, @Nullable Object[] args) {
		try {
			return invokeKotlinFunction(getKotlinFunction(method), target, args);
		}
		catch (InterruptedException e) {
			throw throwAsUncheckedException(e);
		}
	}

	private static <T extends @Nullable Object> T invokeKotlinFunction(KFunction<T> function, @Nullable Object target,
			@Nullable Object[] args) throws InterruptedException {
		if (!isAccessible(function)) {
			setAccessible(function, true);
		}
		return function.callBy(toArgumentMap(target, args, function));
	}

	static @Nullable Object invokeKotlinSuspendingFunction(Method method, @Nullable Object target,
			@Nullable Object[] args) {
		try {
			if (isCrossClassLoader(method)) {
				return invokeKotlinSuspendingFunctionCrossClassLoader(method, target, args);
			}
			return invokeKotlinSuspendingFunction(getKotlinFunction(method), target, args);
		}
		catch (InterruptedException e) {
			throw throwAsUncheckedException(e);
		}
	}

	private static <T extends @Nullable Object> T invokeKotlinSuspendingFunction(KFunction<T> function,
			@Nullable Object target, @Nullable Object[] args) throws InterruptedException {
		if (!isAccessible(function)) {
			setAccessible(function, true);
		}
		return runBlocking(EmptyCoroutineContext.INSTANCE, (__, continuation) -> {
			try {
				return callSuspendBy(function, toArgumentMap(target, args, function), continuation);
			}
			catch (Exception e) {
				throw throwAsUncheckedException(getUnderlyingCause(e));
			}
		});
	}

	private static Map<KParameter, @Nullable Object> toArgumentMap(@Nullable Object target, @Nullable Object[] args,
			KFunction<?> function) {
		Map<KParameter, @Nullable Object> arguments = new HashMap<>(args.length + 1);
		int index = 0;
		for (KParameter parameter : function.getParameters()) {
			switch (parameter.getKind()) {
				case INSTANCE -> arguments.put(parameter, target);
				case VALUE, EXTENSION_RECEIVER -> {
					arguments.put(parameter, args[index]);
					index++;
				}
				default -> throw new JUnitException("Unsupported parameter kind: " + parameter.getKind());
			}
		}
		return arguments;
	}

	private static KFunction<?> getKotlinFunction(Method method) {
		return Preconditions.notNull(ReflectJvmMapping.getKotlinFunction(method),
			() -> "Failed to get Kotlin function for method: " + method);
	}

	// check whether the Continuation parameter was loaded from a different ClassLoader
	static boolean isCrossClassLoader(Method method) {
		int parameterCount = method.getParameterCount();
		if (parameterCount == 0) {
			return false;
		}
		Class<?> lastParam = method.getParameterTypes()[parameterCount - 1];
		if (!"kotlin.coroutines.Continuation".equals(lastParam.getName())) {
			return false;
		}
		try {
			Class<?> junitContinuation = Class.forName("kotlin.coroutines.Continuation");
			return junitContinuation != lastParam;
		}
		catch (ClassNotFoundException ex) {
			return false;
		}
	}

	// Invokes a suspending function via Java reflection, when Kotlin reflection cannot be used
	// due to Continuation being loaded from a different ClassLoader.
	private static Object invokeKotlinSuspendingFunctionCrossClassLoader(Method method, @Nullable Object target,
			@Nullable Object[] args) throws InterruptedException {
		ClassLoader methodClassLoader = method.getDeclaringClass().getClassLoader();
		try {
			Class<?> continuationClass = Class.forName("kotlin.coroutines.Continuation", false, methodClassLoader);

			var future = new CompletableFuture<Object>();

			var continuationProxy = Proxy.newProxyInstance(methodClassLoader, new Class<?>[] { continuationClass },
				new ContinuationInvocationHandler(future, methodClassLoader));

			int argCount = (args != null) ? args.length : 0;
			Object[] invokeArgs = new Object[argCount + 1];
			if (args != null) {
				System.arraycopy(args, 0, invokeArgs, 0, args.length);
			}
			invokeArgs[argCount] = continuationProxy;

			Object result = method.invoke(target, invokeArgs);

			if (isCoroutineSuspended(result, methodClassLoader)) {
				try {
					return future.get();
				}
				catch (ExecutionException ex) {
					Throwable cause = ex.getCause();
					if (cause instanceof RuntimeException runtimeException) {
						throw runtimeException;
					}
					if (cause instanceof Error error) {
						throw error;
					}
					throw new RuntimeException(cause);
				}
			}

			return result;
		}
		catch (InterruptedException ex) {
			throw ex;
		}
		catch (InvocationTargetException ex) {
			Throwable cause = ex.getTargetException();
			if (cause instanceof InterruptedException interruptedException) {
				throw interruptedException;
			}
			throw throwAsUncheckedException(getUnderlyingCause(cause));
		}
		catch (Exception ex) {
			throw throwAsUncheckedException(getUnderlyingCause(ex));
		}
	}

	private static boolean isCoroutineSuspended(Object result, ClassLoader classLoader) {
		try {
			Class<?> intrinsicsClass = Class.forName("kotlin.coroutines.intrinsics.CoroutineSingletons", false,
				classLoader);
			Field field = intrinsicsClass.getDeclaredField("COROUTINE_SUSPENDED");
			Object coroutineSuspended = field.get(null);
			return result == coroutineSuspended;
		}
		catch (ClassNotFoundException | NoSuchFieldException | IllegalAccessException ex) {
			return false;
		}
	}

	private static final class ContinuationInvocationHandler implements InvocationHandler {

		private final CompletableFuture<Object> future;
		private final ClassLoader classLoader;

		ContinuationInvocationHandler(CompletableFuture<Object> future, ClassLoader classLoader) {
			this.future = future;
			this.classLoader = classLoader;
		}

		@Override
		@SuppressWarnings("NullAway")
		public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
			String methodName = method.getName();
			// Called when the suspend function completes or throws.
			if ("resumeWith".equals(methodName) && args.length == 1) {
				Object result = args[0];
				if (isKotlinResultFailure(result)) {
					try {
						Field exception = result.getClass().getDeclaredField("exception");
						exception.setAccessible(true);
						this.future.completeExceptionally((Throwable) exception.get(result));
					}
					catch (ReflectiveOperationException ex) {
						this.future.completeExceptionally(ex);
					}
				}
				else {
					this.future.complete(result);
				}
				return null;
			}
			// Provides a CoroutineContext. Prefers `Dispatchers.Default` if available.
			if ("getContext".equals(methodName) && args.length == 0) {
				Object dispatcher = tryLoadDefaultDispatcher(this.classLoader);
				if (dispatcher != null) {
					return dispatcher;
				}
				// Fallback to EmptyCoroutineContext
				Class<?> emptyContextClass = Class.forName("kotlin.coroutines.EmptyCoroutineContext", false,
					this.classLoader);
				return emptyContextClass.getDeclaredField("INSTANCE").get(null);
			}
			throw new UnsupportedOperationException(methodName);
		}
	}

	private static boolean isKotlinResultFailure(@Nullable Object result) {
		return result != null && "kotlin.Result$Failure".equals(result.getClass().getName());
	}

	// Loads Dispatchers.Default from the target ClassLoader, or returns null if unavailable
	private static @Nullable Object tryLoadDefaultDispatcher(ClassLoader classLoader) {
		try {
			Class<?> dispatchersClass = Class.forName("kotlinx.coroutines.Dispatchers", false, classLoader);
			return dispatchersClass.getDeclaredField("Default").get(null);
		}
		catch (Exception ex) {
			return null;
		}
	}

	private KotlinFunctionUtils() {
	}
}
