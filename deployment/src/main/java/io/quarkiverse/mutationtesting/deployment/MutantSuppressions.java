package io.quarkiverse.mutationtesting.deployment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.FieldInfo;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;
import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig.Suppression;
import io.quarkiverse.mutationtesting.runtime.TypeArguments;

/**
 * Resolves which mutants are suppressed by {@link io.quarkiverse.mutationtesting.SuppressMutant} or by
 * {@code quarkus.mutation-testing.suppress.*}.
 */
final class MutantSuppressions {

    record Rule(String target, String reason) {
    }

    private MutantSuppressions() {
    }

    static Map<Mutant, String> find(IndexView index, Collection<Mutant> mutants, MutationTestingBuildTimeConfig config) {
        List<Rule> rules = new ArrayList<>();
        if (config != null && config.suppress() != null) {
            for (Suppression suppression : config.suppress().values()) {
                rules.add(new Rule(suppression.target(), suppression.reason()));
            }
        }
        return find(index, mutants, rules);
    }

    static Map<Mutant, String> find(IndexView index, Collection<Mutant> mutants, List<Rule> rules) {
        Map<Mutant, String> suppressed = new LinkedHashMap<>();
        for (Mutant mutant : mutants) {
            String reason = findReason(index, mutant, rules);
            if (reason != null) {
                suppressed.put(mutant, reason);
            }
        }
        return suppressed;
    }

    static boolean matchesTarget(Mutant mutant, String target) {
        if (target == null || target.isBlank()) {
            return false;
        }
        String trimmed = target.trim();
        if (trimmed.equals(mutant.name())) {
            return true;
        }
        int hash = trimmed.indexOf('#');
        if (hash < 0) {
            int colon = trimmed.indexOf(':');
            if (colon >= 0) {
                String prefix = trimmed.substring(0, colon);
                return (prefix.equals(mutant.method())
                        || ClassPatterns.select(List.of(prefix), List.of(), mutant.className()))
                        && matchesAnnotation(mutant.annotation(), trimmed.substring(colon + 1));
            }
            return trimmed.equals(mutant.method())
                    || ClassPatterns.select(List.of(trimmed), List.of(), mutant.className());
        }
        String classPattern = trimmed.substring(0, hash);
        if (!ClassPatterns.select(List.of(classPattern), List.of(), mutant.className())) {
            return false;
        }
        String methodAndAnnotation = trimmed.substring(hash + 1);
        int colon = methodAndAnnotation.indexOf(':');
        if (colon < 0) {
            return matchesMethod(mutant, methodAndAnnotation);
        }
        String method = methodAndAnnotation.substring(0, colon);
        String annotation = methodAndAnnotation.substring(colon + 1);
        return matchesMethod(mutant, method) && matchesAnnotation(mutant.annotation(), annotation);
    }

    /**
     * @param method the name of a method, which means every overload, or the name followed by the parameter
     *        types in parentheses as in the name of a mutant, which means one of them
     */
    private static boolean matchesMethod(Mutant mutant, String method) {
        int types = method.indexOf('(');
        if (types < 0) {
            return mutant.methodName().equals(method);
        }
        return mutant.methodName().equals(method.substring(0, types))
                && mutant.methodDescriptor().startsWith("(")
                && method.substring(types).equals("(" + mutant.parameterTypes() + ")");
    }

    private static String findReason(IndexView index, Mutant mutant, List<Rule> rules) {
        ClassInfo declaring = index == null ? null : index.getClassByName(DotName.createSimple(mutant.className()));
        if (declaring != null) {
            if (mutant.parameterIndex() == ActiveMutant.ON_FIELD) {
                FieldInfo field = declaring.field(mutant.methodName());
                if (field != null) {
                    String fieldReason = matchAnnotations(suppressionsOn(field.annotations()), mutant.annotation());
                    if (fieldReason != null) {
                        return fieldReason;
                    }
                }
            } else {
                MethodInfo method = findMethod(declaring, mutant);
                if (method != null) {
                    String methodReason = matchAnnotations(suppressionsOn(method.declaredAnnotations()),
                            mutant.annotation());
                    if (methodReason != null) {
                        return methodReason;
                    }
                }
            }
            String classReason = matchAnnotations(suppressionsOn(declaring.declaredAnnotations()), mutant.annotation());
            if (classReason != null) {
                return classReason;
            }
        }
        for (Rule rule : rules) {
            if (matchesTarget(mutant, rule.target())) {
                return rule.reason();
            }
        }
        return null;
    }

    private static MethodInfo findMethod(ClassInfo declaring, Mutant mutant) {
        for (MethodInfo method : declaring.methods()) {
            if (method.name().equals(mutant.methodName()) && method.descriptor().equals(mutant.methodDescriptor())) {
                return method;
            }
        }
        return null;
    }

    private static List<AnnotationInstance> suppressionsOn(List<AnnotationInstance> annotations) {
        List<AnnotationInstance> found = new ArrayList<>();
        for (AnnotationInstance annotation : annotations) {
            if (annotation.target().kind() != AnnotationTarget.Kind.CLASS
                    && annotation.target().kind() != AnnotationTarget.Kind.METHOD) {
                continue;
            }
            if (DotNames.SUPPRESS_MUTANT.equals(annotation.name())) {
                found.add(annotation);
            } else if (DotNames.SUPPRESS_MUTANT_LIST.equals(annotation.name())) {
                AnnotationValue value = annotation.value();
                if (value != null) {
                    found.addAll(List.of(value.asNestedArray()));
                }
            }
        }
        return found;
    }

    private static String matchAnnotations(List<AnnotationInstance> suppressions, String mutatedAnnotation) {
        for (AnnotationInstance suppression : suppressions) {
            AnnotationValue annotationsValue = suppression.value("annotations");
            String[] annotations = annotationsValue == null ? new String[0] : annotationsValue.asStringArray();
            if (annotations.length == 0 || matchesAny(mutatedAnnotation, annotations)) {
                AnnotationValue reason = suppression.value("reason");
                return reason == null ? "" : reason.asString();
            }
        }
        return null;
    }

    private static boolean matchesAny(String mutatedAnnotation, String[] candidates) {
        for (String candidate : candidates) {
            if (matchesAnnotation(mutatedAnnotation, candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param candidate the name of an annotation, simple or in full, or the label of a mutant that replaces
     *        something, with the value in parentheses for that mutant only and without it for every value. The
     *        name of an annotation is also for the ones on a type argument, and with the type arguments after
     *        it, as in the name of the mutant, for that one only
     */
    private static boolean matchesAnnotation(String mutatedAnnotation, String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        if (matchesName(mutatedAnnotation, trimmed)) {
            return true;
        }
        String onTheElement = TypeArguments.annotationOf(mutatedAnnotation);
        return !onTheElement.equals(mutatedAnnotation) && matchesName(onTheElement, trimmed);
    }

    private static boolean matchesName(String mutatedAnnotation, String candidate) {
        if (candidate.contains(".")) {
            return mutatedAnnotation.equals(candidate);
        }
        String simple = mutatedAnnotation.substring(mutatedAnnotation.lastIndexOf('.') + 1);
        return simple.equals(candidate) || simple.replace('$', '.').equals(candidate)
                || simple.startsWith(candidate + "(");
    }
}
