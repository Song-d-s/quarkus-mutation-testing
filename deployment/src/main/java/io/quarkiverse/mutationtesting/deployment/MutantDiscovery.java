package io.quarkiverse.mutationtesting.deployment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.FieldInfo;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkiverse.mutationtesting.runtime.TypeArguments;

/**
 * Finds the annotation mutants of the indexed classes and decides which of them can be switched at run time.
 */
final class MutantDiscovery {

    private static final String CONSTRUCTOR = "<init>";

    private static final String ANY_USER_ROLE = "**";

    private static final Set<DotName> SECURITY_ON_METHOD = Set.of(
            DotNames.ROLES_ALLOWED,
            DotNames.DENY_ALL,
            DotNames.AUTHENTICATED,
            DotNames.PERMISSIONS_ALLOWED,
            DotNames.PERMISSIONS_ALLOWED_LIST);

    /**
     * Prefixes and not classes, because each of them covers several packages of test annotations.
     */
    private static final List<String> TEST_ANNOTATION_PACKAGES = List.of("org.junit.", "io.quarkus.test.");

    static final Comparator<Mutant> STABLE_ORDER = Comparator.comparing(Mutant::className)
            .thenComparing(Mutant::methodName)
            .thenComparing(Mutant::methodDescriptor)
            .thenComparingInt(Mutant::parameterIndex)
            .thenComparing(Mutant::annotation);

    private MutantDiscovery() {
    }

    /**
     * The selected mutants of the application classes, in a stable order. Test classes are not mutated.
     */
    static Map<Mutant, Switchability> mutants(IndexView index, MutantSelection selection) {
        return mutants(index, selection, KnownConstraints.ofJakartaValidation());
    }

    /**
     * @param constraints which annotations are constraints, when the application has more than the ones of
     *        Jakarta Validation
     */
    static Map<Mutant, Switchability> mutants(IndexView index, MutantSelection selection, KnownConstraints constraints) {
        List<Mutant> found = new ArrayList<>();
        for (ClassInfo declaring : index.getKnownClasses()) {
            if (isPartOfATestClass(index, declaring) || !selection.selects(declaring.name().toString())) {
                continue;
            }
            if (!declaring.hasDeclaredAnnotation(DotNames.INTERCEPTOR)) {
                for (AnnotationInstance annotation : declaring.declaredAnnotations()) {
                    if (annotation.runtimeVisible()
                            && annotation.target().kind() == AnnotationTarget.Kind.CLASS
                            && (selection.security() && isSecurity(annotation.name())
                                    || selection.transaction() && DotNames.TRANSACTIONAL.equals(annotation.name()))) {
                        found.add(new Mutant(declaring.name().toString(), "", "", annotation.name().toString(),
                                ActiveMutant.ON_CLASS));
                        if (selection.security() && hasRolesToDrop(annotation)) {
                            found.add(new Mutant(declaring.name().toString(), "", "", ActiveMutant.ANY_USER_FOR_ROLES,
                                    ActiveMutant.ON_CLASS));
                        }
                    }
                }
            }
            if (selection.validation()) {
                for (FieldInfo field : declaring.fields()) {
                    for (AnnotationInstance annotation : field.annotations()) {
                        if (annotation.runtimeVisible() && annotation.target().kind() == AnnotationTarget.Kind.FIELD
                                && (DotNames.VALID.equals(annotation.name()) || constraints.isConstraint(annotation.name()))) {
                            found.add(new Mutant(declaring.name().toString(), field.name(), field.type().descriptor(),
                                    annotation.name().toString(), ActiveMutant.ON_FIELD));
                        }
                    }
                    for (String onATypeArgument : onTheTypeArguments(field.type(), constraints)) {
                        found.add(new Mutant(declaring.name().toString(), field.name(), field.type().descriptor(),
                                onATypeArgument, ActiveMutant.ON_FIELD));
                    }
                }
            }
            for (MethodInfo method : declaring.methods()) {
                if (!isWrittenInTheSource(method)) {
                    continue;
                }
                for (AnnotationInstance annotation : method.annotations()) {
                    if (annotation.runtimeVisible() && isMutated(annotation.name(), selection, constraints)
                            && !RecordComponentCopies.isCopy(annotation)) {
                        addMutant(found, method, annotation);
                    }
                }
                if (selection.validation() && !RecordComponentCopies.hasTheTypesOfTheComponents(method)) {
                    for (int parameter = ActiveMutant.ON_METHOD; parameter < method.parametersCount(); parameter++) {
                        Type type = parameter == ActiveMutant.ON_METHOD ? method.returnType()
                                : method.parameterType(parameter);
                        for (String onATypeArgument : onTheTypeArguments(type, constraints)) {
                            found.add(new Mutant(declaring.name().toString(), method.name(), method.descriptor(),
                                    onATypeArgument, parameter, isOverloaded(method)));
                        }
                    }
                }
            }
        }
        found.sort(STABLE_ORDER);
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        for (Mutant mutant : found) {
            mutants.put(mutant, switchability(index, mutant, constraints));
        }
        return mutants;
    }

    static boolean isPartOfATestClass(IndexView index, ClassInfo declaring) {
        String name = declaring.name().toString();
        int nested = name.indexOf('$');
        ClassInfo topLevel = nested < 0 ? declaring : index.getClassByName(DotName.createSimple(name.substring(0, nested)));
        return isTestClass(declaring) || topLevel != null && isTestClass(topLevel);
    }

    private static boolean isTestClass(ClassInfo candidate) {
        for (AnnotationInstance annotation : candidate.annotations()) {
            String name = annotation.name().toString();
            for (String testPackage : TEST_ANNOTATION_PACKAGES) {
                if (name.startsWith(testPackage)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void addMutant(List<Mutant> mutants, MethodInfo method, AnnotationInstance annotation) {
        AnnotationTarget target = annotation.target();
        int parameterIndex;
        if (target.kind() == AnnotationTarget.Kind.METHOD) {
            parameterIndex = ActiveMutant.ON_METHOD;
        } else if (target.kind() == AnnotationTarget.Kind.METHOD_PARAMETER) {
            parameterIndex = target.asMethodParameter().position();
        } else {
            return;
        }
        mutants.add(new Mutant(method.declaringClass().name().toString(), method.name(), method.descriptor(),
                annotation.name().toString(), parameterIndex, isOverloaded(method)));
        if (hasRolesToDrop(annotation)) {
            mutants.add(new Mutant(method.declaringClass().name().toString(), method.name(), method.descriptor(),
                    ActiveMutant.ANY_USER_FOR_ROLES, parameterIndex, isOverloaded(method)));
        }
    }

    /**
     * The constraints and {@code @Valid} that are written on the type arguments of the type, which are about
     * the elements that a value of the type holds, each with the indexes of the type arguments that lead to it.
     * <p>
     * A violation of an element of an {@code Optional} is told like one of the {@code Optional} itself, with
     * nothing that says which of the two it is, so its type arguments are left out.
     */
    private static List<String> onTheTypeArguments(Type type, KnownConstraints constraints) {
        List<String> found = new ArrayList<>();
        addOnTheTypeArguments(type, new ArrayList<>(), constraints, found);
        return found;
    }

    private static void addOnTheTypeArguments(Type type, List<Integer> indexes, KnownConstraints constraints,
            List<String> found) {
        if (type.kind() != Type.Kind.PARAMETERIZED_TYPE || DotNames.JAVA_UTIL_OPTIONAL.equals(type.name())) {
            return;
        }
        List<Type> arguments = type.asParameterizedType().arguments();
        for (int index = 0; index < arguments.size(); index++) {
            indexes.add(index);
            for (AnnotationInstance annotation : arguments.get(index).annotations()) {
                if (annotation.runtimeVisible()
                        && (DotNames.VALID.equals(annotation.name()) || constraints.isConstraint(annotation.name()))) {
                    found.add(TypeArguments.of(annotation.name().toString(), indexes));
                }
            }
            addOnTheTypeArguments(arguments.get(index), indexes, constraints, found);
            indexes.remove(indexes.size() - 1);
        }
    }

    /**
     * Whether it is a {@code @RolesAllowed} that asks for more than a user that is logged in, which is all that
     * the role {@code **} asks for.
     */
    private static boolean hasRolesToDrop(AnnotationInstance annotation) {
        if (!DotNames.ROLES_ALLOWED.equals(annotation.name()) || annotation.value() == null) {
            return false;
        }
        for (String role : annotation.value().asStringArray()) {
            if (ANY_USER_ROLE.equals(role)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether the class declares another method with the same name, which the name of a mutant then has to tell
     * apart by the parameter types.
     */
    static boolean isOverloaded(MethodInfo method) {
        int sameName = 0;
        for (MethodInfo candidate : method.declaringClass().methods()) {
            if (candidate.name().equals(method.name()) && isWrittenInTheSource(candidate)) {
                sameName++;
            }
        }
        return sameName > 1;
    }

    /**
     * The compiler adds a bridge method for a method that overrides one with a type parameter, with the same
     * name and the same annotations. It is not a method of its own, and nothing calls it with the types it has.
     */
    static boolean isWrittenInTheSource(MethodInfo method) {
        return !method.isSynthetic() && !method.isBridge();
    }

    private static boolean isMutated(DotName annotation, MutantSelection selection, KnownConstraints constraints) {
        return selection.security() && isSecurity(annotation)
                || selection.transaction() && DotNames.TRANSACTIONAL.equals(annotation)
                || selection.validation() && (DotNames.VALID.equals(annotation) || constraints.isConstraint(annotation));
    }

    /**
     * The policy that {@code @AuthorizationPolicy} names is applied by the HTTP layer and not by a security
     * check, so its mutant is found and never switched.
     */
    private static boolean isSecurity(DotName annotation) {
        return SECURITY_ON_METHOD.contains(annotation) || DotNames.AUTHORIZATION_POLICY.equals(annotation);
    }

    private static Switchability switchability(IndexView index, Mutant mutant, KnownConstraints constraints) {
        boolean dropsTheRoles = ActiveMutant.ANY_USER_FOR_ROLES.equals(mutant.annotation());
        DotName annotation = dropsTheRoles ? DotNames.ROLES_ALLOWED
                : DotName.createSimple(TypeArguments.annotationOf(mutant.annotation()));
        if (mutant.parameterIndex() == ActiveMutant.ON_CLASS) {
            if (SECURITY_ON_METHOD.contains(annotation)) {
                AnnotationInstance endpoint = index.getClassByName(mutant.className())
                        .declaredAnnotation(DotNames.WEB_SOCKET);
                return endpoint != null && endpoint.value("endpointId") != null
                        ? Switchability.CHECKED_ON_THE_UPGRADE
                        : Switchability.SWITCHABLE;
            }
            return DotNames.TRANSACTIONAL.equals(annotation)
                    ? Switchability.SWITCHABLE
                    : Switchability.NO_SWITCH_FOR_ANNOTATION;
        }
        if (mutant.parameterIndex() == ActiveMutant.ON_FIELD) {
            return DotNames.VALID.equals(annotation) ? Switchability.SWITCHABLE
                    : ofAConstraint(annotation, constraints);
        }
        boolean onMethod = mutant.parameterIndex() == ActiveMutant.ON_METHOD;
        boolean security = onMethod && SECURITY_ON_METHOD.contains(annotation);
        boolean transaction = onMethod && DotNames.TRANSACTIONAL.equals(annotation);
        if (!security && !transaction && !DotNames.VALID.equals(annotation)) {
            Switchability ofAConstraint = ofAConstraint(annotation, constraints);
            if (ofAConstraint != Switchability.SWITCHABLE) {
                return ofAConstraint;
            }
        }
        if (CONSTRUCTOR.equals(mutant.methodName())) {
            return Switchability.NO_SWITCH_FOR_ANNOTATION;
        }
        ClassInfo declaring = index.getClassByName(DotName.createSimple(mutant.className()));
        return security && !dropsTheRoles && ClassSecurity.dependsOnTheMethod(index, declaring)
                ? Switchability.SAME_KIND_ON_CLASS
                : Switchability.SWITCHABLE;
    }

    /**
     * A constraint that is repeated is in the {@code List} that is nested in it, which is not switched.
     */
    private static Switchability ofAConstraint(DotName annotation, KnownConstraints constraints) {
        if (!constraints.isConstraint(annotation) || annotation.toString().contains("$")) {
            return Switchability.NO_SWITCH_FOR_ANNOTATION;
        }
        return constraints.isMadeOfOthers(annotation) ? Switchability.MADE_OF_OTHER_CONSTRAINTS : Switchability.SWITCHABLE;
    }
}
