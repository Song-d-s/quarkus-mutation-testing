package io.quarkiverse.mutationtesting.deployment;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkus.arc.processor.BeanInfo;

/**
 * Finds CDI bean business methods whose bodies can be replaced with fixed return values when
 * {@code quarkus.mutation-testing.mutators.method-body} is enabled.
 */
final class MethodBodyDiscovery {

    private static final int BRIDGE_FLAG = 0x00000040;

    private static final Set<String> OBJECT_METHODS = Set.of("equals", "hashCode", "toString", "clone", "finalize");

    private static final List<String> NOTHING = List.of("method-body(void)");

    private static final List<String> FALSE_AND_TRUE = List.of("method-body(false)", "method-body(true)");

    private static final List<String> ZERO_AND_ONE = List.of("method-body(0)", "method-body(1)");

    private static final List<String> ZERO = List.of("method-body(0)");

    private static final List<String> EMPTY_AND_NOT_EMPTY = List.of("method-body(empty)", "method-body(A)");

    private static final List<String> EMPTY = List.of("method-body(empty)");

    private static final List<String> NULL = List.of("method-body(null)");

    private static final Set<DotName> NUMBER_BOXED_TYPES = Set.of(
            DotNames.JAVA_LANG_BYTE,
            DotNames.JAVA_LANG_SHORT,
            DotNames.JAVA_LANG_INTEGER,
            DotNames.JAVA_LANG_LONG,
            DotNames.JAVA_LANG_FLOAT,
            DotNames.JAVA_LANG_DOUBLE);

    private static final Set<DotName> EMPTY_TYPES = Set.of(
            DotNames.JAVA_UTIL_OPTIONAL,
            DotNames.JAVA_UTIL_OPTIONAL_INT,
            DotNames.JAVA_UTIL_OPTIONAL_LONG,
            DotNames.JAVA_UTIL_OPTIONAL_DOUBLE,
            DotNames.JAVA_UTIL_LIST,
            DotNames.JAVA_UTIL_SET,
            DotNames.JAVA_UTIL_MAP,
            DotNames.JAVA_UTIL_COLLECTION,
            DotNames.JAVA_LANG_ITERABLE,
            DotNames.JAVA_UTIL_STREAM,
            DotNames.MUTINY_MULTI);

    private MethodBodyDiscovery() {
    }

    static boolean isEligibleBeanClass(ClassInfo clazz) {
        int flags = clazz.flags();
        return !Modifier.isFinal(flags)
                && !Modifier.isAbstract(flags)
                && !Modifier.isInterface(flags)
                && !clazz.isEnum()
                && !clazz.isRecord()
                && !clazz.isAnnotation()
                && !clazz.isSynthetic()
                && !clazz.hasDeclaredAnnotation(DotNames.INTERCEPTOR);
    }

    static boolean isEligibleMethod(MethodInfo method) {
        String name = method.name();
        if ("<init>".equals(name) || "<clinit>".equals(name) || OBJECT_METHODS.contains(name)) {
            return false;
        }
        short flags = method.flags();
        return !Modifier.isPrivate(flags)
                && !Modifier.isStatic(flags)
                && !Modifier.isFinal(flags)
                && !Modifier.isAbstract(flags)
                && !Modifier.isNative(flags)
                && !method.isSynthetic()
                && (flags & BRIDGE_FLAG) == 0;
    }

    /**
     * What the body of a method with this return type is replaced with, one mutant for each. A type with two
     * values has both, because a test that only checks one of them kills the mutant of the other and leaves
     * the method looking tested.
     */
    static List<String> replacementLabels(Type returnType) {
        if (returnType.kind() == Type.Kind.VOID || DotNames.JAVA_LANG_VOID.equals(returnType.name())) {
            return NOTHING;
        }
        if (returnType.kind() == Type.Kind.PRIMITIVE) {
            return switch (returnType.asPrimitiveType().primitive()) {
                case BOOLEAN -> FALSE_AND_TRUE;
                case CHAR -> ZERO;
                default -> ZERO_AND_ONE;
            };
        }
        DotName name = returnType.name();
        if (DotNames.JAVA_LANG_BOOLEAN.equals(name)) {
            return FALSE_AND_TRUE;
        }
        if (DotNames.JAVA_LANG_CHARACTER.equals(name)) {
            return ZERO;
        }
        if (NUMBER_BOXED_TYPES.contains(name)) {
            return ZERO_AND_ONE;
        }
        if (DotNames.JAVA_LANG_STRING.equals(name)) {
            return EMPTY_AND_NOT_EMPTY;
        }
        if (EMPTY_TYPES.contains(name)) {
            return EMPTY;
        }
        return NULL;
    }

    static Map<Mutant, Switchability> mutants(IndexView rootIndex, Collection<BeanInfo> beans,
            MutantSelection selection) {
        if (!selection.methodBody()) {
            return Map.of();
        }
        Set<Mutant> discovered = new LinkedHashSet<>();
        for (BeanInfo bean : beans) {
            if (!bean.isClassBean() || bean.isInterceptor() || bean.getBeanClass() == null) {
                continue;
            }
            DotName beanClassDotName = bean.getBeanClass();
            ClassInfo beanClass = rootIndex.getClassByName(beanClassDotName);
            if (beanClass == null || !isEligibleBeanClass(beanClass)
                    || MutantDiscovery.isPartOfATestClass(rootIndex, beanClass)
                    || !selection.selects(beanClassDotName.toString())) {
                continue;
            }
            String className = beanClass.name().toString();
            for (MethodInfo method : beanClass.methods()) {
                if (!isEligibleMethod(method)) {
                    continue;
                }
                for (String label : replacementLabels(method.returnType())) {
                    discovered.add(new Mutant(className, method.name(), method.descriptor(), label,
                            ActiveMutant.ON_METHOD_BODY, MutantDiscovery.isOverloaded(method)));
                }
            }
        }
        List<Mutant> sorted = new ArrayList<>(discovered);
        sorted.sort(MutantDiscovery.STABLE_ORDER);
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        for (Mutant mutant : sorted) {
            mutants.put(mutant, Switchability.SWITCHABLE);
        }
        return mutants;
    }
}
