package io.quarkiverse.mutationtesting.deployment;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;
import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig.Scope;

/**
 * Which of the annotation mutants of the application are tried.
 *
 * @param includeClasses the classes that are mutated, every class when empty
 * @param excludeClasses the classes that are not mutated, whatever is included
 * @param onlyClasses when present, restricts mutation to these top-level classes
 */
record MutantSelection(boolean security, boolean transaction, boolean validation, boolean interceptorBindings,
        boolean methodBody, List<String> includeClasses, List<String> excludeClasses,
        Optional<Set<String>> onlyClasses) {

    MutantSelection(boolean security, boolean transaction, boolean validation, List<String> includeClasses,
            List<String> excludeClasses) {
        this(security, transaction, validation, true, false, includeClasses, excludeClasses, Optional.empty());
    }

    MutantSelection(boolean security, boolean transaction, boolean validation, List<String> includeClasses,
            List<String> excludeClasses, Optional<Set<String>> onlyClasses) {
        this(security, transaction, validation, true, false, includeClasses, excludeClasses, onlyClasses);
    }

    static MutantSelection everything() {
        return new MutantSelection(true, true, true, true, false, List.of(), List.of(), Optional.empty());
    }

    /**
     * Whether the annotations of the given class are mutated.
     */
    boolean selects(String className) {
        if (onlyClasses.isPresent() && !onlyClasses.get().contains(topLevelClass(className))) {
            return false;
        }
        return ClassPatterns.select(includeClasses, excludeClasses, className);
    }

    static MutantSelection of(MutationTestingBuildTimeConfig config) {
        return new MutantSelection(config.mutators().security(), config.mutators().transaction(),
                config.mutators().validation(), config.mutators().interceptorBindings(),
                config.mutators().methodBody(),
                config.includeClasses().orElse(List.of()), config.excludeClasses().orElse(List.of()), Optional.empty());
    }

    /**
     * @param moduleDirectories the directories of the modules whose classes are mutated
     */
    static MutantSelection of(MutationTestingBuildTimeConfig config, Collection<Path> moduleDirectories) {
        Optional<Set<String>> onlyClasses = Optional.empty();
        if (config.scope() == Scope.CHANGED) {
            Set<String> changed = new TreeSet<>();
            for (Path moduleDirectory : moduleDirectories) {
                changed.addAll(ChangedClasses.find(moduleDirectory, config.changed().base()));
            }
            onlyClasses = Optional.of(changed);
        }
        return new MutantSelection(config.mutators().security(), config.mutators().transaction(),
                config.mutators().validation(), config.mutators().interceptorBindings(),
                config.mutators().methodBody(),
                config.includeClasses().orElse(List.of()), config.excludeClasses().orElse(List.of()), onlyClasses);
    }

    private static String topLevelClass(String className) {
        int packageEnd = className.lastIndexOf('.');
        int nested = className.indexOf('$', packageEnd + 1);
        return nested < 0 ? className : className.substring(0, nested);
    }
}
