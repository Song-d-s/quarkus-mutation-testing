package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.ElementsReport;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;

class ElementsReportTest {

    private static final String SERVICE = "com.acme.OrderService";

    private static final String FILE = "src/main/java/com/acme/OrderService.java";

    private static final Mutant CANCEL = new Mutant(SERVICE, "cancel", "()V", "jakarta.transaction.Transactional",
            ActiveMutant.ON_METHOD);

    private static final Mutant FIND = new Mutant(SERVICE, "find", "()V", "jakarta.annotation.security.RolesAllowed",
            ActiveMutant.ON_METHOD);

    private static final String ROLLS_BACK = "com.acme.OrderTest#cancelRollsBack()";

    @Test
    void everyMutantIsInItsFileWhereItIsInTheSourceWithTheTestsThatReachIt() {
        String json = ElementsReport.json(
                List.of(new Entry(CANCEL, Status.KILLED, ROLLS_BACK), new Entry(FIND, Status.UNDECIDED, ROLLS_BACK)),
                List.of(CANCEL.name() + "\t" + FILE + "\t/work/" + FILE + "\t3\t5\t3\t19",
                        FIND.name() + "\t" + FILE + "\t/work/" + FILE + "\t8\t5\t8\t27"),
                List.of("com.acme.OrderTest\t" + CANCEL.method() + "\t" + ROLLS_BACK),
                Map.of("/work/" + FILE, "List<Order> orders;\n")::get);

        assertThat(json).startsWith("{\"schemaVersion\":\"2\",\"thresholds\":{\"high\":80,\"low\":60},")
                .contains("\"files\":{\"" + FILE + "\":{\"language\":\"java\",\"source\":\"List\\u003cOrder> orders;\\n\"",
                        "{\"id\":\"" + CANCEL.name() + "\",\"mutatorName\":\"RemoveTransactionAnnotation\","
                                + "\"description\":\"removed @Transactional from the method\","
                                + "\"location\":{\"start\":{\"line\":3,\"column\":5},\"end\":{\"line\":3,\"column\":19}},"
                                + "\"status\":\"Killed\",\"killedBy\":[\"" + ROLLS_BACK + "\"],\"coveredBy\":[\""
                                + ROLLS_BACK + "\"]}",
                        "\"status\":\"RuntimeError\",\"statusReason\":\"Not decided: " + ROLLS_BACK
                                + " also fails without a mutant.\"",
                        "\"testFiles\":{\"com.acme.OrderTest\":{\"tests\":[{\"id\":\"" + ROLLS_BACK
                                + "\",\"name\":\"cancelRollsBack()\"}]}}");
    }

    @Test
    void aMutantWhoseSourceWasNotFoundIsShownInALineThatIsMadeUpForIt() {
        Mutant permission = new Mutant("quarkus.http.auth.permission", "admin", "", "authenticated",
                ActiveMutant.ON_CONFIG);

        String json = ElementsReport.json(
                List.of(new Entry(FIND, Status.NOT_SWITCHED, "NO_SWITCH_FOR_ANNOTATION"),
                        new Entry(permission, Status.SURVIVED, "")),
                List.of(FIND.name() + "\tcom/acme/OrderService.java\t\t1\t1\t1\t1"), List.of(), path -> null);

        assertThat(json).contains(
                "\"application.properties\":{\"language\":\"properties\","
                        + "\"source\":\"quarkus.http.auth.permission.admin.policy=authenticated\"",
                "\"location\":{\"start\":{\"line\":1,\"column\":1},\"end\":{\"line\":1,\"column\":56}},"
                        + "\"status\":\"Survived\"",
                "\"com/acme/OrderService.java\":{\"language\":\"java\",\"source\":\"// " + FIND.name() + "\"",
                "\"status\":\"Ignored\",\"statusReason\":\"Not switched: ");
    }

    @Test
    void thePageHasTheReportAndTheComponentInIt() {
        String page = ElementsReport.html("{\"files\":{}}", "var component = '</script>';");

        assertThat(page).contains("<script>\nvar component = '<\\/script>';\n</script>",
                "<mutation-test-report-app", ".report = {\"files\":{}};");
        assertThat(ElementsReport.html("{}", null)).contains("<script src=\"https://");
    }
}
