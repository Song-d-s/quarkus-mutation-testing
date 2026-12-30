package io.quarkiverse.mutationtesting.it.multimodule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;

/**
 * Reads the report that the tests of this module left behind when they ran with
 * {@code quarkus.mutation-testing.enabled}. It only runs in the Surefire execution that names the report.
 */
@EnabledIfSystemProperty(named = MultiModuleReportCheck.REPORT_PROPERTY, matches = ".+")
class MultiModuleReportCheck {

    static final String REPORT_PROPERTY = "mutation.report";

    private static final String STOCK = "io.quarkiverse.mutationtesting.it.library.Warehouse#stock:";

    private static final String NOBODY_ELSE = "io.quarkiverse.mutationtesting.it.multimodule.StockResourceTest#nobodyElseReadsTheStock()";

    @Test
    void theAnnotationOfAnotherModuleOfTheBuildIsMutatedAndTheTestsOfThisModuleKillIt() throws IOException {
        assertThat(MutationReport.read(Path.of(System.getProperty(REPORT_PROPERTY))))
                .extracting(entry -> entry.mutant().name(), Entry::status, Entry::detail)
                .containsExactly(
                        tuple(STOCK + "jakarta.annotation.security.RolesAllowed", Status.KILLED, NOBODY_ELSE),
                        tuple(STOCK + "roles-allowed(authenticated)", Status.KILLED, NOBODY_ELSE));
    }
}
