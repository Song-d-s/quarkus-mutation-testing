package io.quarkiverse.mutationtesting.runtime;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.executable.ExecutableValidator;

/**
 * Validates a method call and leaves out the violations that the active mutant would not produce.
 * <p>
 * Without a constraint, the violation of that constraint on that element is gone and the others stay.
 * Without {@code @Valid}, the violations found inside the value are gone and the violations of the
 * constraints on the element itself stay. An annotation on a type argument, as in
 * {@code List<@NotBlank String>}, is about the elements that the value holds in the same way.
 * <p>
 * A constraint or {@code @Valid} can be declared by an interface or a class above the one of the called
 * method. The mutant of that declaration acts on the call as well, and what another declaration of the same
 * method asks for stays.
 */
final class SwitchableExecutableValidator implements ExecutableValidator {

    private static final String VALID = "jakarta.validation.Valid";

    private final ExecutableValidator original;
    private final Map<Method, List<Method>> declarations;

    /**
     * @param declarations every method that was validated so far, with itself and the methods it overrides
     */
    SwitchableExecutableValidator(ExecutableValidator original, Map<Method, List<Method>> declarations) {
        this.original = original;
        this.declarations = declarations;
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateParameters(T object, Method method, Object[] parameterValues,
            Class<?>... groups) {
        List<Method> declared = declarationsOf(method);
        reached(declared);
        if (parameterValues != null) {
            for (int i = 0; i < parameterValues.length; i++) {
                if (parameterValues[i] != null && hasValidOnParameter(declared, i)) {
                    SwitchableFieldValidation.recordCoverage(parameterValues[i]);
                }
            }
        }
        Set<ConstraintViolation<T>> remaining = withoutActiveMutant(
                original.validateParameters(object, method, parameterValues, groups), declared);
        return SwitchableFieldValidation.withoutActiveFieldMutant(remaining, method, parameterValues, null);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateReturnValue(T object, Method method, Object returnValue,
            Class<?>... groups) {
        List<Method> declared = declarationsOf(method);
        reached(declared);
        if (returnValue != null && hasValidOnMethod(declared)) {
            SwitchableFieldValidation.recordCoverage(returnValue);
        }
        Set<ConstraintViolation<T>> remaining = withoutActiveMutant(
                original.validateReturnValue(object, method, returnValue, groups), declared);
        return SwitchableFieldValidation.withoutActiveFieldMutant(remaining, method, null, returnValue);
    }

    private static boolean hasValidOnParameter(List<Method> declared, int parameterIndex) {
        for (Method declaration : declared) {
            if (parameterIndex < declaration.getParameterCount()
                    && hasValid(declaration, parameterIndex)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasValidOnMethod(List<Method> declared) {
        for (Method declaration : declared) {
            if (hasValid(declaration, ActiveMutant.ON_METHOD)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the value is validated as a bean, or the elements that it holds are.
     */
    private static boolean hasValid(Method method, int parameterIndex) {
        if (annotationOn(method, parameterIndex, VALID) != null) {
            return true;
        }
        for (Annotation onATypeArgument : TypeArguments.annotationsOf(typeOf(method, parameterIndex))) {
            if (onATypeArgument.annotationType().getName().equals(VALID)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateConstructorParameters(Constructor<? extends T> constructor,
            Object[] parameterValues, Class<?>... groups) {
        return original.validateConstructorParameters(constructor, parameterValues, groups);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateConstructorReturnValue(Constructor<? extends T> constructor,
            T createdObject, Class<?>... groups) {
        return original.validateConstructorReturnValue(constructor, createdObject, groups);
    }

    private List<Method> declarationsOf(Method method) {
        List<Method> declared = declarations.get(method);
        if (declared == null) {
            declared = methodAndTheOnesItOverrides(method);
            declarations.put(method, declared);
        }
        return declared;
    }

    private static List<Method> methodAndTheOnesItOverrides(Method method) {
        List<Method> found = new ArrayList<>();
        found.add(method);
        Set<Class<?>> visited = new HashSet<>();
        Deque<Class<?>> toVisit = new ArrayDeque<>();
        addSupertypes(method.getDeclaringClass(), toVisit);
        while (!toVisit.isEmpty()) {
            Class<?> type = toVisit.poll();
            if (visited.add(type)) {
                found.addAll(overriddenIn(type, method));
                addSupertypes(type, toVisit);
            }
        }
        return List.copyOf(found);
    }

    /**
     * A type that declares the method with the same parameter types declares no other that it overrides. Only
     * the method of a type with a type parameter has other types, which the ones of the method are assigned to,
     * and an overload with such types is not taken for it.
     */
    private static List<Method> overriddenIn(Class<?> type, Method by) {
        List<Method> withTheSameTypes = new ArrayList<>();
        List<Method> withAssignableTypes = new ArrayList<>();
        for (Method candidate : type.getDeclaredMethods()) {
            if (isOverridden(candidate, by)) {
                (Arrays.equals(candidate.getParameterTypes(), by.getParameterTypes()) ? withTheSameTypes
                        : withAssignableTypes).add(candidate);
            }
        }
        return withTheSameTypes.isEmpty() ? withAssignableTypes : withTheSameTypes;
    }

    private static void addSupertypes(Class<?> type, Deque<Class<?>> supertypes) {
        if (type.getSuperclass() != null) {
            supertypes.add(type.getSuperclass());
        }
        for (Class<?> implemented : type.getInterfaces()) {
            supertypes.add(implemented);
        }
    }

    private static boolean isOverridden(Method candidate, Method by) {
        if (!candidate.getName().equals(by.getName()) || candidate.isBridge()
                || Modifier.isStatic(candidate.getModifiers()) || Modifier.isPrivate(candidate.getModifiers())
                || candidate.getParameterCount() != by.getParameterCount()) {
            return false;
        }
        Class<?>[] expected = candidate.getParameterTypes();
        Class<?>[] actual = by.getParameterTypes();
        for (int i = 0; i < expected.length; i++) {
            if (!expected[i].isAssignableFrom(actual[i])) {
                return false;
            }
        }
        return true;
    }

    private static void reached(List<Method> declared) {
        for (Method declaration : declared) {
            MutantCoverage.reached(declaration.getDeclaringClass().getName(), declaration.getName(),
                    ActiveMutant.parameterTypesOf(declaration));
        }
    }

    private static <T> Set<ConstraintViolation<T>> withoutActiveMutant(Set<ConstraintViolation<T>> violations,
            List<Method> declared) {
        if (violations.isEmpty() || ActiveMutant.current() == null) {
            return violations;
        }
        Removed removed = removedByActiveMutant(declared);
        if (removed == null) {
            return violations;
        }
        String annotation = TypeArguments.annotationOf(removed.annotation());
        List<Integer> typeArguments = TypeArguments.indexesOf(removed.annotation());
        boolean cascade = annotation.equals(VALID);
        if (cascade && isDeclaredByAnother(removed, declared)) {
            return violations;
        }
        Annotation constraint = cascade ? null : annotationOn(removed.from(), removed.parameterIndex(), removed.annotation());
        Set<ConstraintViolation<T>> remaining = new LinkedHashSet<>();
        Set<String> withoutTheConstraint = new HashSet<>();
        for (ConstraintViolation<T> violation : violations) {
            Place place = placeOf(violation);
            boolean gone = false;
            if (place != null && place.parameterIndex() == removed.parameterIndex()
                    && place.inTheValue().isOf(cascade, typeArguments)) {
                if (cascade) {
                    gone = true;
                } else {
                    Annotation violated = violation.getConstraintDescriptor().getAnnotation();
                    gone = (constraint == null
                            ? violated.annotationType().getName().equals(annotation)
                            : violated.equals(constraint))
                            && withoutTheConstraint.add(valueOf(violation));
                }
            }
            if (!gone) {
                remaining.add(violation);
            }
        }
        return remaining;
    }

    /**
     * One value has one violation of the constraint less, so that the violation of the same constraint that
     * another declaration of the method asks for stays. The path tells the elements of a list or of a map
     * apart, and the ones of a set are told apart by what they are.
     */
    private static String valueOf(ConstraintViolation<?> violation) {
        return violation.getPropertyPath() + "@" + System.identityHashCode(violation.getInvalidValue());
    }

    private static Removed removedByActiveMutant(List<Method> declared) {
        for (Method declaration : declared) {
            String className = declaration.getDeclaringClass().getName();
            for (int index = ActiveMutant.ON_METHOD; index < declaration.getParameterCount(); index++) {
                String annotation = ActiveMutant.annotationRemovedFrom(className, declaration.getName(),
                        ActiveMutant.parameterTypesOf(declaration), index);
                if (annotation != null) {
                    return new Removed(declaration, index, annotation);
                }
            }
        }
        return null;
    }

    private static boolean isDeclaredByAnother(Removed removed, List<Method> declared) {
        for (Method declaration : declared) {
            if (declaration != removed.from()
                    && annotationOn(declaration, removed.parameterIndex(), removed.annotation()) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param mutated the name of an annotation, with the type arguments that lead to it if it is on one
     */
    private static Annotation annotationOn(Method method, int parameterIndex, String mutated) {
        List<Integer> typeArguments = TypeArguments.indexesOf(mutated);
        String annotationName = TypeArguments.annotationOf(mutated);
        if (!typeArguments.isEmpty()) {
            return TypeArguments.annotationAt(typeOf(method, parameterIndex), typeArguments, annotationName);
        }
        Annotation[] onElement = parameterIndex == ActiveMutant.ON_METHOD ? method.getAnnotations()
                : method.getParameterAnnotations()[parameterIndex];
        for (Annotation annotation : onElement) {
            if (annotation.annotationType().getName().equals(annotationName)) {
                return annotation;
            }
        }
        return null;
    }

    private static AnnotatedType typeOf(Method method, int parameterIndex) {
        return parameterIndex == ActiveMutant.ON_METHOD ? method.getAnnotatedReturnType()
                : method.getAnnotatedParameterTypes()[parameterIndex];
    }

    private static Place placeOf(ConstraintViolation<?> violation) {
        Iterator<Path.Node> path = violation.getPropertyPath().iterator();
        if (!path.hasNext()) {
            return null;
        }
        path.next();
        if (!path.hasNext()) {
            return null;
        }
        Path.Node element = path.next();
        int parameterIndex;
        if (element.getKind() == ElementKind.PARAMETER) {
            parameterIndex = element.as(Path.ParameterNode.class).getParameterIndex();
        } else if (element.getKind() == ElementKind.RETURN_VALUE) {
            parameterIndex = ActiveMutant.ON_METHOD;
        } else {
            return null;
        }
        return new Place(parameterIndex, TypeArguments.wayTo(path));
    }

    /**
     * What the active mutant takes away: an annotation of one declaration of the called method.
     *
     * @param parameterIndex the index of the parameter, or {@link ActiveMutant#ON_METHOD} for the method itself
     */
    private record Removed(Method from, int parameterIndex, String annotation) {
    }

    /**
     * Where a violation was found: on a parameter or on the return value, or inside the value that is there.
     */
    private record Place(int parameterIndex, TypeArguments.Way inTheValue) {
    }
}
