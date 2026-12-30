package io.quarkiverse.mutationtesting.deployment;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;

/**
 * The test classes that JUnit repeats for the mutants, for a run to tell that it only saw a part of them.
 */
final class RepeatedTestClasses {

    private RepeatedTestClasses() {
    }

    /**
     * @param marked the classes and annotations that get {@code @MutationRun}
     * @param runsElsewhere the annotation of a subclass that runs the tests of a marked class against the
     *        packaged application, which is not a run of the mutants
     * @return how many classes JUnit runs with it: the marked ones, the ones that have a marked annotation
     *         and their subclasses, without the abstract ones
     */
    static int count(IndexView index, Collection<ClassInfo> marked, DotName runsElsewhere) {
        Set<DotName> seen = new HashSet<>();
        Deque<ClassInfo> next = new ArrayDeque<>(marked);
        int repeated = 0;
        while (!next.isEmpty()) {
            ClassInfo type = next.poll();
            if (!seen.add(type.name()) || type.hasDeclaredAnnotation(runsElsewhere)) {
                continue;
            }
            if (type.isAnnotation()) {
                for (AnnotationInstance use : index.getAnnotations(type.name())) {
                    if (use.target().kind() == AnnotationTarget.Kind.CLASS) {
                        next.add(use.target().asClass());
                    }
                }
                continue;
            }
            if (!type.isAbstract() && !type.isInterface()) {
                repeated++;
            }
            next.addAll(index.getAllKnownSubclasses(type.name()));
        }
        return repeated;
    }
}
