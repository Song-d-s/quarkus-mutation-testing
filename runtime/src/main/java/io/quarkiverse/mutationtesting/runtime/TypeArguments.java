package io.quarkiverse.mutationtesting.runtime;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import jakarta.validation.ElementKind;
import jakarta.validation.Path;

/**
 * An annotation that is written on a type argument and not on the element itself, as {@code @NotBlank} in
 * {@code List<@NotBlank String>}.
 * <p>
 * Its mutant has the indexes of the type arguments that lead to it after the name of the annotation:
 * {@code jakarta.validation.constraints.NotBlank<0>} here, and {@code jakarta.validation.Valid<1,0>} for
 * {@code Map<String, List<@Valid Item>>}.
 */
public final class TypeArguments {

    private TypeArguments() {
    }

    /**
     * What a mutant has as its annotation when the annotation is on a type argument.
     */
    public static String of(String annotation, List<Integer> indexes) {
        StringBuilder written = new StringBuilder(annotation).append('<');
        for (int i = 0; i < indexes.size(); i++) {
            written.append(i == 0 ? "" : ",").append(indexes.get(i));
        }
        return written.append('>').toString();
    }

    /**
     * The name of the annotation, without the type arguments if it has them.
     */
    public static String annotationOf(String annotation) {
        int open = startOfTheIndexes(annotation);
        return open < 0 ? annotation : annotation.substring(0, open);
    }

    /**
     * The indexes of the type arguments that lead to the annotation, and none when it is on the element itself.
     */
    public static List<Integer> indexesOf(String annotation) {
        int open = startOfTheIndexes(annotation);
        if (open < 0) {
            return List.of();
        }
        List<Integer> indexes = new ArrayList<>();
        for (String index : annotation.substring(open + 1, annotation.length() - 1).split(",")) {
            indexes.add(Integer.valueOf(index));
        }
        return indexes;
    }

    private static int startOfTheIndexes(String annotation) {
        int open = annotation.lastIndexOf('<');
        if (open <= 0 || !annotation.endsWith(">")) {
            return -1;
        }
        boolean digitExpected = true;
        for (int at = open + 1; at < annotation.length() - 1; at++) {
            char character = annotation.charAt(at);
            boolean digit = character >= '0' && character <= '9';
            if (!digit && (digitExpected || character != ',')) {
                return -1;
            }
            digitExpected = !digit;
        }
        return digitExpected ? -1 : open;
    }

    /**
     * The annotation with the given name on the type argument that the indexes lead to, or {@code null} when
     * the type has no such type argument or the type argument has no such annotation.
     */
    static Annotation annotationAt(AnnotatedType declared, List<Integer> indexes, String annotationName) {
        AnnotatedType type = declared;
        for (int index : indexes) {
            if (!(type instanceof AnnotatedParameterizedType parameterized)
                    || index >= parameterized.getAnnotatedActualTypeArguments().length) {
                return null;
            }
            type = parameterized.getAnnotatedActualTypeArguments()[index];
        }
        for (Annotation annotation : type.getAnnotations()) {
            if (annotation.annotationType().getName().equals(annotationName)) {
                return annotation;
            }
        }
        return null;
    }

    /**
     * The annotations of the type arguments of the type, however deep they are.
     */
    static List<Annotation> annotationsOf(AnnotatedType declared) {
        List<Annotation> found = new ArrayList<>();
        addAnnotationsOf(declared, found);
        return found;
    }

    private static void addAnnotationsOf(AnnotatedType type, List<Annotation> found) {
        if (type instanceof AnnotatedParameterizedType parameterized) {
            for (AnnotatedType argument : parameterized.getAnnotatedActualTypeArguments()) {
                found.addAll(List.of(argument.getAnnotations()));
                addAnnotationsOf(argument, found);
            }
        }
    }

    /**
     * Reads the rest of the path of a violation, after the node of the parameter, return value or field that
     * the violation was found in.
     */
    static Way wayTo(Iterator<Path.Node> afterTheElement) {
        List<Integer> typeArguments = new ArrayList<>();
        boolean intoABean = false;
        while (afterTheElement.hasNext()) {
            Path.Node node = afterTheElement.next();
            if (intoABean) {
                continue;
            }
            ElementKind kind = node.getKind();
            if (kind == ElementKind.CONTAINER_ELEMENT) {
                Integer index = node.as(Path.ContainerElementNode.class).getTypeArgumentIndex();
                typeArguments.add(index == null ? -1 : index);
            } else if (kind == ElementKind.PROPERTY || kind == ElementKind.BEAN) {
                intoABean = true;
                Integer index = kind == ElementKind.PROPERTY
                        ? node.as(Path.PropertyNode.class).getTypeArgumentIndex()
                        : node.as(Path.BeanNode.class).getTypeArgumentIndex();
                if (index != null) {
                    typeArguments.add(index);
                }
            }
        }
        return new Way(typeArguments, intoABean);
    }

    /**
     * How a violation is reached from the value of a parameter, return value or field.
     *
     * @param typeArguments the indexes of the type arguments of the containers that it goes through, with the
     *        one of the elements that are validated as beans when it ends inside one of them
     * @param intoABean whether the violation is inside a bean, which is where {@code @Valid} leads to, and not
     *        of the value or of one of its elements
     */
    record Way(List<Integer> typeArguments, boolean intoABean) {

        /**
         * Whether it is the way that the annotation of the mutant opens, which for {@code @Valid} on the
         * element itself is any way into a bean.
         */
        boolean isOf(boolean cascade, List<Integer> ofTheMutant) {
            return cascade ? intoABean && (ofTheMutant.isEmpty() || typeArguments.equals(ofTheMutant))
                    : !intoABean && typeArguments.equals(ofTheMutant);
        }
    }
}
