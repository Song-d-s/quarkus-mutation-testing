package io.quarkiverse.mutationtesting.runtime;

import java.lang.annotation.Annotation;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant.FieldMutant;

/**
 * Records which field constraints and cascaded {@code @Valid} fields a validation run reaches, and filters
 * violations produced while a field annotation mutant is active.
 */
final class SwitchableFieldValidation {

    private static final String VALID = "jakarta.validation.Valid";

    private static final Map<Class<?>, List<ValidatedField>> VALIDATED_FIELDS = new ConcurrentHashMap<>();

    private SwitchableFieldValidation() {
    }

    static void recordCoverage(Object value) {
        if (value == null) {
            return;
        }
        recordCoverage(value, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static void recordCoverage(Object value, Set<Object> visited) {
        if (value == null) {
            return;
        }
        Class<?> type = value.getClass();
        if (type.isArray()) {
            if (!visited.add(value)) {
                return;
            }
            if (!type.getComponentType().isPrimitive()) {
                int length = Array.getLength(value);
                for (int i = 0; i < length; i++) {
                    recordCoverage(Array.get(value, i), visited);
                }
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            if (!visited.add(value)) {
                return;
            }
            for (Object element : iterable) {
                recordCoverage(element, visited);
            }
            return;
        }
        if (value instanceof Map<?, ?> map) {
            if (!visited.add(value)) {
                return;
            }
            for (Object element : map.values()) {
                recordCoverage(element, visited);
            }
            return;
        }
        if (isPlatformType(type) || !visited.add(value)) {
            return;
        }
        for (ValidatedField entry : validatedFields(type)) {
            Field field = entry.field();
            MutantCoverage.reachedField(field.getDeclaringClass().getName(), field.getName());
            if (entry.cascaded()) {
                try {
                    recordCoverage(field.get(value), visited);
                } catch (IllegalAccessException ignored) {
                }
            }
        }
    }

    static void recordPropertyCoverage(Class<?> beanType, String propertyName) {
        if (beanType == null || propertyName == null || isPlatformType(beanType)) {
            return;
        }
        Field field = findField(beanType, propertyName);
        if (field != null && hasValidatedAnnotation(field)) {
            MutantCoverage.reachedField(field.getDeclaringClass().getName(), field.getName());
        }
    }

    static <T> Set<ConstraintViolation<T>> withoutActiveFieldMutant(Set<ConstraintViolation<T>> violations,
            Object rootValue, Class<?> rootType) {
        if (violations.isEmpty()) {
            return violations;
        }
        FieldMutant removed = ActiveMutant.fieldMutant();
        if (removed == null) {
            return violations;
        }
        return filterViolations(violations, removed, null, rootValue, rootType);
    }

    static <T> Set<ConstraintViolation<T>> withoutActiveFieldMutant(Set<ConstraintViolation<T>> violations,
            Method method, Object[] parameterValues, Object returnValue) {
        if (violations.isEmpty()) {
            return violations;
        }
        FieldMutant removed = ActiveMutant.fieldMutant();
        if (removed == null) {
            return violations;
        }
        return filterViolations(violations, removed, new ExecutableContext(method, parameterValues, returnValue),
                null, null);
    }

    private static <T> Set<ConstraintViolation<T>> filterViolations(Set<ConstraintViolation<T>> violations,
            FieldMutant removed, ExecutableContext executable, Object rootValue, Class<?> rootType) {
        boolean cascade = VALID.equals(TypeArguments.annotationOf(removed.annotation()));
        Set<ConstraintViolation<T>> remaining = new LinkedHashSet<>();
        for (ConstraintViolation<T> violation : violations) {
            boolean gone = cascade
                    ? isInsideRemovedValidField(violation, removed, executable, rootValue, rootType)
                    : isViolationOfRemovedFieldConstraint(violation, removed, rootType);
            if (!gone) {
                remaining.add(violation);
            }
        }
        return remaining;
    }

    private static boolean isInsideRemovedValidField(ConstraintViolation<?> violation, FieldMutant removed,
            ExecutableContext executable, Object rootValue, Class<?> rootType) {
        Iterator<Path.Node> path = violation.getPropertyPath().iterator();
        Class<?> currentType = rootType != null ? rootType : violation.getRootBeanClass();
        Object currentValue = rootValue != null ? rootValue : violation.getRootBean();

        if (executable != null) {
            if (!path.hasNext()) {
                return false;
            }
            Path.Node first = path.next();
            if (first.getKind() == ElementKind.METHOD && path.hasNext()) {
                Path.Node element = path.next();
                if (element.getKind() == ElementKind.PARAMETER) {
                    int index = element.as(Path.ParameterNode.class).getParameterIndex();
                    currentType = executable.method().getParameterTypes()[index];
                    currentValue = executable.parameterValues() != null && index < executable.parameterValues().length
                            ? executable.parameterValues()[index]
                            : null;
                    if (currentValue != null) {
                        currentType = currentValue.getClass();
                    }
                } else if (element.getKind() == ElementKind.RETURN_VALUE) {
                    currentType = executable.method().getReturnType();
                    currentValue = executable.returnValue();
                    if (currentValue != null) {
                        currentType = currentValue.getClass();
                    }
                } else {
                    return false;
                }
            }
        }

        while (path.hasNext()) {
            Path.Node node = path.next();
            if (node.getKind() != ElementKind.PROPERTY) {
                continue;
            }
            Class<?> lookupType = currentValue != null ? currentValue.getClass() : currentType;
            Field field = lookupType == null ? null : findField(lookupType, node.getName());
            if (field == null) {
                return false;
            }
            if (field.getName().equals(removed.fieldName())
                    && field.getDeclaringClass().getName().equals(removed.className())) {
                return TypeArguments.wayTo(path).isOf(true, TypeArguments.indexesOf(removed.annotation()));
            }
            Object nextValue = readField(field, currentValue);
            currentValue = unwrapContainerValue(nextValue, path);
            currentType = currentValue != null ? currentValue.getClass() : elementTypeOf(field);
        }
        return false;
    }

    private static boolean isViolationOfRemovedFieldConstraint(ConstraintViolation<?> violation, FieldMutant removed,
            Class<?> rootType) {
        String annotation = TypeArguments.annotationOf(removed.annotation());
        List<Path.Node> afterTheField = null;
        for (Path.Node node : violation.getPropertyPath()) {
            if (node.getKind() == ElementKind.PROPERTY) {
                afterTheField = node.getName().equals(removed.fieldName()) ? new ArrayList<>() : null;
            } else if (afterTheField != null) {
                afterTheField.add(node);
            }
        }
        if (afterTheField == null || !TypeArguments.wayTo(afterTheField.iterator()).isOf(false,
                TypeArguments.indexesOf(removed.annotation()))) {
            return false;
        }
        Object leafBean = violation.getLeafBean();
        Class<?> beanClass = leafBean != null ? leafBean.getClass()
                : (rootType != null ? rootType : violation.getRootBeanClass());
        if (beanClass == null) {
            return false;
        }
        Field field = findField(beanClass, removed.fieldName());
        if (field == null || !field.getDeclaringClass().getName().equals(removed.className())) {
            return false;
        }
        Annotation violated = violation.getConstraintDescriptor().getAnnotation();
        Annotation onField = annotationOn(field, removed.annotation());
        return onField == null
                ? violated.annotationType().getName().equals(annotation)
                : violated.equals(onField);
    }

    private static Object readField(Field field, Object target) {
        if (target == null) {
            return null;
        }
        try {
            field.trySetAccessible();
            return field.get(target);
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    private static Object unwrapContainerValue(Object value, Iterator<Path.Node> remaining) {
        if (value instanceof Collection<?> || value instanceof Map<?, ?> || (value != null && value.getClass().isArray())) {
            return null;
        }
        return value;
    }

    private static Class<?> elementTypeOf(Field field) {
        Type genericType = field.getGenericType();
        if (genericType instanceof ParameterizedType parameterized) {
            Type[] args = parameterized.getActualTypeArguments();
            if (args.length == 1 && args[0] instanceof Class<?> argClass) {
                return argClass;
            }
            if (args.length == 2 && args[1] instanceof Class<?> mapValueClass) {
                return mapValueClass;
            }
        }
        Class<?> raw = field.getType();
        return raw.isArray() ? raw.getComponentType() : raw;
    }

    /**
     * @param mutated the name of an annotation, with the type arguments that lead to it if it is on one
     */
    private static Annotation annotationOn(Field field, String mutated) {
        List<Integer> typeArguments = TypeArguments.indexesOf(mutated);
        String annotationName = TypeArguments.annotationOf(mutated);
        if (!typeArguments.isEmpty()) {
            return TypeArguments.annotationAt(field.getAnnotatedType(), typeArguments, annotationName);
        }
        for (Annotation annotation : field.getAnnotations()) {
            if (annotation.annotationType().getName().equals(annotationName)) {
                return annotation;
            }
        }
        return null;
    }

    private static Field findField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null && !isPlatformType(current)) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private static List<ValidatedField> validatedFields(Class<?> type) {
        return VALIDATED_FIELDS.computeIfAbsent(type, SwitchableFieldValidation::scanFields);
    }

    private static List<ValidatedField> scanFields(Class<?> type) {
        List<ValidatedField> fields = new ArrayList<>();
        Class<?> current = type;
        while (current != null && !isPlatformType(current)) {
            for (Field field : current.getDeclaredFields()) {
                boolean hasValid = false;
                boolean hasConstraint = false;
                for (Annotation annotation : validationOf(field)) {
                    String name = annotation.annotationType().getName();
                    if (VALID.equals(name)) {
                        hasValid = true;
                    } else if (annotation.annotationType().isAnnotationPresent(Constraint.class)) {
                        hasConstraint = true;
                    }
                }
                if (hasValid || hasConstraint) {
                    field.trySetAccessible();
                    fields.add(new ValidatedField(field, hasValid));
                }
            }
            current = current.getSuperclass();
        }
        return List.copyOf(fields);
    }

    /**
     * The annotations of the field and the ones of the type arguments of its type, which are about the
     * elements that its value holds.
     */
    private static List<Annotation> validationOf(Field field) {
        List<Annotation> found = new ArrayList<>(List.of(field.getAnnotations()));
        found.addAll(TypeArguments.annotationsOf(field.getAnnotatedType()));
        return found;
    }

    private static boolean hasValidatedAnnotation(Field field) {
        for (Annotation annotation : validationOf(field)) {
            String name = annotation.annotationType().getName();
            if (VALID.equals(name) || annotation.annotationType().isAnnotationPresent(Constraint.class)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPlatformType(Class<?> type) {
        Package pkg = type.getPackage();
        if (pkg == null) {
            return type.isPrimitive();
        }
        String name = pkg.getName();
        return name.startsWith("java.") || name.startsWith("jakarta.") || name.startsWith("jdk.");
    }

    private record ValidatedField(Field field, boolean cascaded) {
    }

    private record ExecutableContext(Method method, Object[] parameterValues, Object returnValue) {
    }
}
