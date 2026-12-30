package io.quarkiverse.mutationtesting.runtime;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.ClassTemplate;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Makes JUnit repeat a test class for the annotation mutants that its tests reach.
 * <p>
 * It is not meant to be written in a test. The extension adds it to every {@code @QuarkusTest} class
 * while the application is built for the tests, when {@code quarkus.mutation-testing.enabled} is set.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Inherited
@ClassTemplate
@ExtendWith(MutantInvocations.class)
public @interface MutationRun {

    /**
     * The file that the report of the run is written to.
     */
    String report();

    /**
     * The most mutants that the run tries, or {@link RunLimit#NONE}.
     */
    int maxMutants() default RunLimit.NONE;

    /**
     * The milliseconds after which the run tries no further mutant, or {@link RunLimit#NONE}.
     */
    long timeBudgetMillis() default RunLimit.NONE;

    /**
     * How many times the time that a test took without a mutant it may take with one, or {@code 0} for a test
     * that is never stopped.
     */
    double timeoutFactor() default 1.25;

    /**
     * The milliseconds that are added to the time that a test may take with a mutant.
     */
    long timeoutConstantMillis() default 10_000;

    /**
     * The least share of killed mutants, in percent, or {@link Thresholds#NONE}.
     */
    int failUnder() default Thresholds.NONE;

    /**
     * Whether a mutant that no test reaches fails the run.
     */
    boolean failOnUncovered() default false;

    /**
     * Path to a PIT {@code mutations.xml} file or directory to merge with this run's XML report.
     */
    String pitXml() default "";

    /**
     * Whether surviving {@code @Transactional} mutants without observed transactional work are marked as
     * likely equivalent.
     */
    boolean markLikelyEquivalent() default true;

    /**
     * Comma-separated report formats to produce at the end of a run ({@code console}, {@code xml},
     * {@code json}, {@code html}).
     */
    String reportFormats() default "console,xml";

    /**
     * How tests that fail to repeat cleanly are handled ({@code ignore} or {@code fail}).
     */
    String nonRepeatableTests() default "ignore";

    /**
     * Whether to confirm every mutant kill by running the mutant a second time.
     */
    boolean confirmKills() default false;

    /**
     * Whether every test of the class runs again with a mutant, and not only the ones that reach it.
     */
    boolean repeatEveryTest() default false;

    /**
     * How many test classes of the build are repeated for the mutants, or {@code 0} when that is not known.
     */
    int testClasses() default 0;
}
