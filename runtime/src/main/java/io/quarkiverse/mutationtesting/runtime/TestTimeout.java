package io.quarkiverse.mutationtesting.runtime;

/**
 * How long a test may take with a mutant: {@code quarkus.mutation-testing.timeout-factor} and
 * {@code quarkus.mutation-testing.timeout-constant}.
 *
 * @param factor how many times the time that the test took without a mutant it may take, or {@code 0} for a
 *        test that is never stopped
 * @param constantMillis the milliseconds that are added to it
 */
public record TestTimeout(double factor, long constantMillis) {

    public boolean isSet() {
        return factor > 0;
    }

    public long limitMillis(long withoutMutantMillis) {
        return (long) (withoutMutantMillis * factor) + constantMillis;
    }
}
