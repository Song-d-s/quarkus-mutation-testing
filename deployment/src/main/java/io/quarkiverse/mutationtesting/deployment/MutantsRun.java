package io.quarkiverse.mutationtesting.deployment;

import java.util.function.BooleanSupplier;

import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;

/**
 * Whether the tests run with the mutants. Only then does the application of the tests get the switches, so that
 * a run without the mutants has the application that it would have without the extension.
 */
final class MutantsRun implements BooleanSupplier {

    private final MutationTestingBuildTimeConfig config;

    MutantsRun(MutationTestingBuildTimeConfig config) {
        this.config = config;
    }

    @Override
    public boolean getAsBoolean() {
        return config.enabled();
    }

    /**
     * Whether the tests that a change of a class concerns have to be found, which is for a run with the mutants
     * and for continuous testing that runs the mutants of the classes that changed.
     */
    static final class OrFollowsChanges implements BooleanSupplier {

        private final MutationTestingBuildTimeConfig config;

        OrFollowsChanges(MutationTestingBuildTimeConfig config) {
            this.config = config;
        }

        @Override
        public boolean getAsBoolean() {
            return config.enabled() || config.continuousTesting().enabled();
        }
    }
}
