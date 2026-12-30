package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutantCoverage;
import io.quarkiverse.mutationtesting.runtime.MutantInvocations;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.MutationRun;
import io.quarkiverse.mutationtesting.runtime.Switchability;

public class MutantInvocationsTest {

    static final String REPORT = "target/mutant-invocations-test/mutations.tsv";

    private static final Mutant SAVE = new Mutant("org.acme.Ledger", "save", "()V", "jakarta.transaction.Transactional",
            ActiveMutant.ON_METHOD);

    private static final Mutant REFUND = new Mutant("org.acme.Ledger", "refund", "()V",
            "jakarta.annotation.security.RolesAllowed", ActiveMutant.ON_METHOD);

    private static final Mutant AUDIT = new Mutant("org.acme.Audit", "record", "()V",
            "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD);

    private static final Mutant POST = new Mutant("org.acme.Ledger", "post", "(Ljava/lang/String;)V",
            "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD, true);

    private static final Mutant POST_ALL = new Mutant("org.acme.Ledger", "post", "(Ljava/util/List;)V",
            "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD, true);

    /**
     * The line without parameter types that the coverage also has for a method that was reached.
     */
    private static final Mutant POST_WHATEVER_THE_PARAMETERS = new Mutant("org.acme.Ledger", "post", "",
            "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD);

    /**
     * The session listener of Quarkus releases the configuration of the class loader when a session
     * closes, which would break the Quarkus tests that run after this one in the same JVM.
     */
    private static final LauncherConfig WITHOUT_SESSION_LISTENERS = LauncherConfig.builder()
            .enableLauncherSessionListenerAutoRegistration(false).build();

    private static final List<String> REPETITIONS = new CopyOnWriteArrayList<>();

    private static final ThreadLocal<String> MUTANT_OF_THE_CALL = new ThreadLocal<>();

    private static volatile boolean killSave = true;

    private static volatile boolean flakyOnce;

    private static volatile boolean ignoresTheInterrupt;

    private static volatile boolean released;

    private static Path mutantsOfTheApplication;

    @BeforeAll
    static void locateMutantsResource() throws URISyntaxException {
        Path testClasses = Path.of(MutantInvocationsTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        mutantsOfTheApplication = testClasses.resolve(MutationReport.MUTANTS_RESOURCE);
    }

    @BeforeEach
    void resetState() throws IOException {
        REPETITIONS.clear();
        killSave = true;
        flakyOnce = false;
        Path report = Path.of(REPORT);
        Files.deleteIfExists(report);
        Files.deleteIfExists(report.resolveSibling("coverage.tsv"));
        Files.deleteIfExists(report.resolveSibling(MutantInvocations.NON_REPEATABLE_TESTS_FILE));
        System.clearProperty(MutantInvocations.REPORT_PROPERTY);
        System.clearProperty(MutantInvocations.ONLY_MUTANT_PROPERTY);
        System.clearProperty(MutantInvocations.ONLY_CLASSES_PROPERTY);
        System.clearProperty(MutantInvocations.REPORT_FORMATS_PROPERTY);
        System.clearProperty("io.quarkiverse.mutationtesting.finished-classes." + REPORT);
        System.clearProperty(ActiveMutant.PROPERTY);
        System.clearProperty(MutantCoverage.FILE_PROPERTY);
    }

    private static void writeMutants(Mutant... mutants) throws IOException {
        Map<Mutant, Switchability> map = new java.util.LinkedHashMap<>();
        for (Mutant mutant : mutants) {
            map.put(mutant, Switchability.SWITCHABLE);
        }
        MutationReport.write(mutantsOfTheApplication, MutationReport.of(map).entries());
    }

    @AfterAll
    static void removeTheMutants() throws IOException {
        Files.deleteIfExists(mutantsOfTheApplication);
    }

    @Test
    public void aMutantThatAnEarlierTestClassKilledIsNotTriedAgain() throws IOException {
        writeMutants(SAVE);
        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(FirstCase.class), selectClass(SecondCase.class))
                .configurationParameter("junit.jupiter.testclass.order.default", ClassOrderer.ClassName.class.getName())
                .build());

        assertThat(REPETITIONS).containsExactly(
                "FirstCase without a mutant",
                "FirstCase with " + SAVE.name(),
                "FirstCase without a mutant",
                "SecondCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).singleElement().satisfies(entry -> {
            assertThat(entry).extracting(Entry::mutant, Entry::status).containsExactly(SAVE, Status.KILLED);
            assertThat(entry.detail()).contains("FirstCase#");
        });
    }

    @Test
    public void aTestClassThatSurefireRepeatsKeepsWhatTheRunFound() throws IOException {
        writeMutants(SAVE);
        String javaCommand = System.getProperty("sun.java.command");
        System.setProperty("sun.java.command", "/tmp/surefire/surefirebooter-20260101000000000_3.jar");
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(FirstCase.class), selectClass(QuietCase.class)).build());
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(QuietCase.class)).build());
        } finally {
            System.setProperty("sun.java.command", javaCommand);
        }

        assertThat(MutationReport.read(Path.of(REPORT))).singleElement()
                .extracting(Entry::mutant, Entry::status).containsExactly(SAVE, Status.KILLED);
    }

    @Test
    public void ofTwoOverloadsOnlyTheOneThatTheTestClassReachesIsTried() throws IOException {
        writeMutants(POST, POST_ALL);

        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(OneOverloadCase.class))
                .build());

        assertThat(REPETITIONS).containsExactly(
                "OneOverloadCase without a mutant",
                "OneOverloadCase with " + POST.name(),
                "OneOverloadCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).extracting(Entry::mutant, Entry::status).containsExactly(
                tuple(POST, Status.SURVIVED),
                tuple(POST_ALL, Status.NO_COVERAGE));
    }

    @Test
    public void aDynamicTestKillsAMutantWithoutFailingTheRun() throws IOException {
        writeMutants(SAVE);
        SummaryGeneratingListener summary = new SummaryGeneratingListener();

        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(DynamicCase.class))
                .build(), summary);

        assertThat(summary.getSummary().getFailures()).isEmpty();
        assertThat(MutationReport.read(Path.of(REPORT)))
                .containsExactly(new Entry(SAVE, Status.KILLED, DynamicCase.class.getName() + "#saves()[#1]"));
    }

    @Test
    public void onlyTheNamedMutantIsTriedAndUntouchedResultsArePreserved() throws IOException {
        writeMutants(SAVE, REFUND);
        Path report = Path.of(REPORT);
        MutationReport.write(report, List.of(
                new Entry(SAVE, Status.KILLED, "OldTest#old()"),
                new Entry(REFUND, Status.SURVIVED, "com.acme.OldTest")));

        killSave = false;
        System.setProperty(MutantInvocations.ONLY_MUTANT_PROPERTY, SAVE.name());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(BothMethodsCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_MUTANT_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly(
                "BothMethodsCase without a mutant",
                "BothMethodsCase with " + SAVE.name(),
                "BothMethodsCase without a mutant");
        assertThat(MutationReport.read(report)).containsExactly(
                new Entry(SAVE, Status.SURVIVED, BothMethodsCase.class.getName()),
                new Entry(REFUND, Status.SURVIVED, "com.acme.OldTest"));
    }

    @Test
    public void runningOneMutantWithoutAnExistingReportOnlyRecordsThatMutant() throws IOException {
        writeMutants(SAVE, REFUND);
        System.setProperty(MutantInvocations.ONLY_MUTANT_PROPERTY, SAVE.name());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(BothMethodsCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_MUTANT_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly(
                "BothMethodsCase without a mutant",
                "BothMethodsCase with " + SAVE.name(),
                "BothMethodsCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).singleElement().satisfies(entry -> {
            assertThat(entry).extracting(Entry::mutant, Entry::status).containsExactly(SAVE, Status.KILLED);
            assertThat(entry.detail()).contains("BothMethodsCase#");
        });
    }

    @Test
    public void onlyMutantsOfTheNamedClassesAreTriedAndUntouchedResultsArePreserved() throws IOException {
        writeMutants(SAVE, AUDIT);
        Path report = Path.of(REPORT);
        MutationReport.write(report, List.of(
                new Entry(SAVE, Status.KILLED, "OldTest#old()"),
                new Entry(AUDIT, Status.SURVIVED, "com.acme.OldAuditTest")));

        killSave = false;
        System.setProperty(MutantInvocations.ONLY_CLASSES_PROPERTY, SAVE.className());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(LedgerAndAuditCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_CLASSES_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly(
                "LedgerAndAuditCase without a mutant",
                "LedgerAndAuditCase with " + SAVE.name(),
                "LedgerAndAuditCase without a mutant");
        assertThat(MutationReport.read(report)).containsExactly(
                new Entry(SAVE, Status.SURVIVED, LedgerAndAuditCase.class.getName()),
                new Entry(AUDIT, Status.SURVIVED, "com.acme.OldAuditTest"));
    }

    @Test
    public void runningSelectedClassesWithoutAnExistingReportOnlyRecordsThoseClasses() throws IOException {
        writeMutants(SAVE, AUDIT);
        System.setProperty(MutantInvocations.ONLY_CLASSES_PROPERTY, SAVE.className());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(LedgerAndAuditCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_CLASSES_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly(
                "LedgerAndAuditCase without a mutant",
                "LedgerAndAuditCase with " + SAVE.name(),
                "LedgerAndAuditCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).singleElement().satisfies(entry -> {
            assertThat(entry).extracting(Entry::mutant, Entry::status).containsExactly(SAVE, Status.KILLED);
            assertThat(entry.detail()).contains("LedgerAndAuditCase#");
        });
    }

    @Test
    public void timeBudgetLimitsASelectedClassesRun() throws IOException {
        writeMutants(SAVE, REFUND, AUDIT);
        System.setProperty(MutantInvocations.ONLY_CLASSES_PROPERTY, SAVE.className());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(TimedBothMethodsCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_CLASSES_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly("TimedBothMethodsCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).containsExactly(
                new Entry(SAVE, Status.NOT_RUN, TimedBothMethodsCase.class.getName()),
                new Entry(REFUND, Status.NOT_RUN, TimedBothMethodsCase.class.getName()));
    }

    @Test
    public void confirmKillsFiltersIntermittentFailuresAndConfirmsRepeatableKills() throws IOException {
        writeMutants(SAVE);
        killSave = false;
        flakyOnce = true;

        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(ConfirmingCase.class))
                .build());

        assertThat(REPETITIONS).containsExactly(
                "ConfirmingCase without a mutant",
                "ConfirmingCase with " + SAVE.name(),
                "ConfirmingCase with " + SAVE.name(),
                "ConfirmingCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).singleElement()
                .satisfies(entry -> assertThat(entry.status()).isEqualTo(Status.UNDECIDED));
        assertThat(Files.readAllLines(Path.of(REPORT).resolveSibling(MutantInvocations.NON_REPEATABLE_TESTS_FILE)))
                .containsExactly(ConfirmingCase.class.getName() + "#saves()");

        resetState();
        writeMutants(SAVE);
        killSave = true;
        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(ConfirmingCase.class))
                .build());

        assertThat(MutationReport.read(Path.of(REPORT))).singleElement()
                .satisfies(entry -> assertThat(entry.status()).isEqualTo(Status.KILLED));
    }

    @Test
    public void withAMutantOnlyTheTestsThatReachItRunAndOnlyUntilOneOfThemFails() throws IOException {
        writeMutants(SAVE);
        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(ThreeTestsCase.class)).build());

        assertThat(REPETITIONS).filteredOn(repetition -> repetition.endsWith(SAVE.name())).hasSize(1);
        assertThat(REPETITIONS).filteredOn(repetition -> repetition.endsWith("without a mutant")).hasSize(3 + 2);
        assertThat(MutationReport.read(Path.of(REPORT))).singleElement()
                .satisfies(entry -> assertThat(entry.status()).isEqualTo(Status.KILLED));

        resetState();
        writeMutants(SAVE);
        killSave = false;
        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(ThreeTestsCase.class)).build());

        assertThat(REPETITIONS).filteredOn(repetition -> repetition.endsWith(SAVE.name())).hasSize(2);
    }

    @Test
    public void aClassThatSetsTheOrderOfItsTestsOrAsksForEveryTestRepeatsAllOfThem() throws IOException {
        for (Class<?> testClass : List.of(OrderedCase.class, EveryTestCase.class)) {
            resetState();
            writeMutants(SAVE);
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(testClass)).build());

            assertThat(REPETITIONS).filteredOn(repetition -> repetition.endsWith(SAVE.name())).hasSize(3);
            assertThat(REPETITIONS).filteredOn(repetition -> repetition.endsWith("without a mutant")).hasSize(3 + 3);
        }
    }

    @Test
    public void aTestThatDoesNotEndWithAMutantIsStoppedAndTheMutantTimedOut() throws IOException {
        for (boolean ignored : List.of(false, true)) {
            resetState();
            writeMutants(SAVE);
            killSave = false;
            ignoresTheInterrupt = ignored;
            SummaryGeneratingListener summary = new SummaryGeneratingListener();
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(WaitingCase.class)).build(), summary);

            assertThat(summary.getSummary().getFailures()).isEmpty();
            assertThat(MutationReport.read(Path.of(REPORT))).containsExactly(
                    new Entry(SAVE, Status.TIMED_OUT, WaitingCase.class.getName() + "#firstWaitsForWhatWasSaved()"));
            assertThat(REPETITIONS).filteredOn(repetition -> repetition.endsWith(SAVE.name())).hasSize(1);
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
        }
    }

    @Test
    public void theReportIsWrittenWhileATestThatWasStoppedGoesOn() throws Exception {
        writeMutants(SAVE, REFUND);
        killSave = false;
        released = false;
        CompletableFuture<Void> run = CompletableFuture.runAsync(() -> LauncherFactory.create(WITHOUT_SESSION_LISTENERS)
                .execute(LauncherDiscoveryRequestBuilder.request().selectors(selectClass(StuckCase.class)).build()));
        try {
            Path report = Path.of(REPORT);
            for (int tries = 0; tries < 200 && !Files.exists(report); tries++) {
                Thread.sleep(50);
            }

            assertThat(MutationReport.read(report)).extracting(Entry::mutant, Entry::status)
                    .containsExactly(tuple(SAVE, Status.TIMED_OUT), tuple(REFUND, Status.NOT_RUN));
        } finally {
            released = true;
            run.get(30, TimeUnit.SECONDS);
        }

        assertThat(MutationReport.read(Path.of(REPORT))).extracting(Entry::mutant, Entry::status)
                .containsExactly(tuple(SAVE, Status.TIMED_OUT), tuple(REFUND, Status.SURVIVED));
    }

    @Test
    public void failsRunWhenNonRepeatableTestsAreConfiguredToFail() throws IOException {
        writeMutants(SAVE);
        killSave = false;
        SummaryGeneratingListener summary = new SummaryGeneratingListener();

        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(FailOnNonRepeatableCase.class))
                .build(), summary);

        assertThat(summary.getSummary().getFailures()).singleElement()
                .satisfies(failure -> assertThat(failure.getException().getMessage())
                        .contains("non-repeatable test failed to repeat cleanly",
                                FailOnNonRepeatableCase.class.getName() + "#flakyAfterMutants()"));
    }

    /**
     * What a test of an application does when it calls {@code Ledger#save}, which only works inside a
     * transaction.
     */
    static void save(Class<?> testClass) {
        call(testClass, SAVE);
    }

    static void call(Class<?> testClass, Mutant... reached) {
        String mutant = System.getProperty(ActiveMutant.PROPERTY);
        MUTANT_OF_THE_CALL.set(mutant);
        REPETITIONS.add(testClass.getSimpleName() + (mutant == null ? " without a mutant" : " with " + mutant));
        try {
            for (Mutant target : reached) {
                Files.writeString(Path.of(System.getProperty(MutantCoverage.FILE_PROPERTY)),
                        testClass.getName() + "\t" + target.method() + "\t"
                                + System.getProperty(MutantCoverage.CURRENT_TEST_NAME_PROPERTY) + System.lineSeparator(),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (killSave && SAVE.name().equals(mutant)) {
            fail("Nothing was saved, because there was no transaction");
        }
    }

    @MutationRun(report = REPORT)
    static class FirstCase {

        @Test
        void saves() {
            save(FirstCase.class);
        }
    }

    @MutationRun(report = REPORT)
    static class QuietCase {

        @Test
        void reachesNoMutant() {
            call(QuietCase.class);
        }
    }

    @MutationRun(report = REPORT)
    static class DynamicCase {

        @TestFactory
        DynamicTest saves() {
            return DynamicTest.dynamicTest("saves", () -> save(DynamicCase.class));
        }
    }

    @MutationRun(report = REPORT)
    static class SecondCase {

        @Test
        void savesToo() {
            save(SecondCase.class);
        }
    }

    @MutationRun(report = REPORT)
    static class BothMethodsCase {

        @Test
        void savesAndRefunds() {
            call(BothMethodsCase.class, SAVE, REFUND);
        }
    }

    @MutationRun(report = REPORT)
    static class OneOverloadCase {

        @Test
        void postsOne() {
            call(OneOverloadCase.class, POST_WHATEVER_THE_PARAMETERS, POST);
        }
    }

    @MutationRun(report = REPORT, timeBudgetMillis = 0)
    static class TimedBothMethodsCase {

        @Test
        void savesAndRefunds() {
            call(TimedBothMethodsCase.class, SAVE, REFUND);
        }
    }

    @MutationRun(report = REPORT)
    static class LedgerAndAuditCase {

        @Test
        void savesAndAudits() {
            call(LedgerAndAuditCase.class, SAVE, AUDIT);
        }
    }

    @MutationRun(report = REPORT, confirmKills = true)
    static class ConfirmingCase {

        @Test
        void saves() {
            save(ConfirmingCase.class);
            if (SAVE.name().equals(System.getProperty(ActiveMutant.PROPERTY)) && flakyOnce) {
                flakyOnce = false;
                fail("Intermittent single-run failure");
            }
        }
    }

    @MutationRun(report = REPORT)
    static class ThreeTestsCase {

        @Test
        void saves() {
            save(getClass());
        }

        @Test
        void savesOnceMore() {
            save(getClass());
        }

        @Test
        void reachesNothing() {
            call(getClass());
        }
    }

    @MutationRun(report = REPORT)
    @TestMethodOrder(MethodOrderer.MethodName.class)
    static class OrderedCase extends ThreeTestsCase {
    }

    @MutationRun(report = REPORT, repeatEveryTest = true)
    static class EveryTestCase extends ThreeTestsCase {
    }

    @MutationRun(report = REPORT, timeoutConstantMillis = 300)
    @TestMethodOrder(MethodOrderer.MethodName.class)
    static class WaitingCase {

        @Test
        void thenSaves() {
            save(WaitingCase.class);
        }

        /**
         * Polls for what only a transaction leaves behind, either in a way that an interrupt ends or in one
         * that only ends when the mutant is off.
         */
        @Test
        void firstWaitsForWhatWasSaved() throws InterruptedException {
            save(WaitingCase.class);
            while (SAVE.name().equals(System.getProperty(ActiveMutant.PROPERTY))) {
                if (ignoresTheInterrupt) {
                    Thread.interrupted();
                    Thread.onSpinWait();
                } else {
                    Thread.sleep(60_000);
                }
            }
        }
    }

    @MutationRun(report = REPORT, timeoutConstantMillis = 300)
    static class StuckCase {

        @Test
        void goesOnWhateverHappens() {
            call(StuckCase.class, SAVE, REFUND);
            while (SAVE.name().equals(MUTANT_OF_THE_CALL.get()) && !released) {
                Thread.interrupted();
                Thread.onSpinWait();
            }
        }
    }

    @MutationRun(report = REPORT, nonRepeatableTests = "fail")
    static class FailOnNonRepeatableCase {

        @Test
        void flakyAfterMutants() {
            boolean afterMutants = REPETITIONS.size() >= 2 && System.getProperty(ActiveMutant.PROPERTY) == null;
            save(FailOnNonRepeatableCase.class);
            if (afterMutants) {
                fail("State polluted by earlier mutant run");
            }
        }
    }
}
