package io.quarkiverse.mutationtesting.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;

/**
 * The result of a run in the JSON format of the mutation testing elements of Stryker, and the page that shows
 * it with their web component.
 * <p>
 * The format has no status for every result, so a mutant that could not be decided is a {@code RuntimeError},
 * one that was not run is {@code Pending}, and one that is not switched, suppressed or likely equivalent is
 * {@code Ignored}. Each of them says why. A mutant whose source was not found is shown in a line that is made
 * up for it.
 */
public final class ElementsReport {

    public static final String JSON_FILE = "mutations.json";

    public static final String HTML_FILE = "mutations.html";

    /**
     * The file next to the report that says where every mutant is, written when the application is built:
     * name of the mutant, path of the file as the report shows it, path to read the source from or nothing,
     * and the lines and columns where the mutant starts and ends, separated by tabs.
     */
    public static final String LOCATIONS_FILE = "mutant-locations.tsv";

    /**
     * The web component, copied next to the report when the application is built.
     */
    public static final String SCRIPT_FILE = "mutation-test-elements.js";

    private static final String SCRIPT_ELSEWHERE = "https://www.unpkg.com/mutation-testing-elements";

    private ElementsReport() {
    }

    private record Location(String file, String source, int startLine, int startColumn, int endLine, int endColumn) {
    }

    private static final class MutatedFile {

        private final List<String> madeUp = new ArrayList<>();
        private final List<String> mutants = new ArrayList<>();
        private String source;
    }

    /**
     * @param locations the lines of {@link #LOCATIONS_FILE}
     * @param coverage the lines of the coverage file of the run
     * @param sourceAt gives the text of a source file, or {@code null}
     */
    public static String json(List<Entry> entries, List<String> locations, List<String> coverage,
            Function<String, String> sourceAt) {
        Map<String, Location> locationOf = new HashMap<>();
        for (String line : locations) {
            String[] columns = line.split("\t", -1);
            if (columns.length == 7) {
                locationOf.put(columns[0], new Location(columns[1], columns[2], Integer.parseInt(columns[3]),
                        Integer.parseInt(columns[4]), Integer.parseInt(columns[5]), Integer.parseInt(columns[6])));
            }
        }
        Map<String, Set<String>> testsReaching = new HashMap<>();
        Map<String, Set<String>> testsOf = new TreeMap<>();
        for (String line : coverage) {
            String[] columns = line.split("\t", 3);
            if (columns.length == 3) {
                testsReaching.computeIfAbsent(columns[1], method -> new TreeSet<>()).add(columns[2]);
                remember(columns[2], testsOf);
            }
        }
        Map<String, MutatedFile> files = new TreeMap<>();
        for (Entry entry : entries) {
            Mutant mutant = entry.mutant();
            Location location = locationOf.get(mutant.name());
            String source = location == null || location.source().isEmpty() ? null : sourceAt.apply(location.source());
            MutatedFile file = files.computeIfAbsent(location == null ? fileNamedAfter(mutant) : location.file(),
                    path -> new MutatedFile());
            StringBuilder json = new StringBuilder("{\"id\":").append(quoted(mutant.name()))
                    .append(",\"mutatorName\":").append(quoted(PitXmlReport.mutator(mutant)))
                    .append(",\"description\":").append(quoted(PitXmlReport.description(mutant)));
            if (source == null) {
                file.madeUp.add(madeUpLine(mutant));
                position(json, file.madeUp.size(), 1, file.madeUp.size(), madeUpLine(mutant).length() + 1);
            } else {
                file.source = source;
                position(json, location.startLine(), location.startColumn(), location.endLine(),
                        location.endColumn());
            }
            json.append(",\"status\":").append(quoted(status(entry.status())));
            String reason = reason(entry);
            if (reason != null) {
                json.append(",\"statusReason\":").append(quoted(reason));
            }
            if (entry.status() == Status.KILLED) {
                remember(entry.detail(), testsOf);
                json.append(",\"killedBy\":[").append(quoted(entry.detail())).append(']');
            }
            Set<String> reaching = testsReaching.get(mutant.method());
            if (reaching != null && entry.status() != Status.NO_COVERAGE) {
                json.append(",\"coveredBy\":[");
                String separator = "";
                for (String test : reaching) {
                    json.append(separator).append(quoted(test));
                    separator = ",";
                }
                json.append(']');
            }
            file.mutants.add(json.append('}').toString());
        }
        StringBuilder json = new StringBuilder("{\"schemaVersion\":\"2\",\"thresholds\":{\"high\":80,\"low\":60},")
                .append("\"framework\":{\"name\":\"Quarkus Mutation Testing\"},\"files\":{");
        String separator = "";
        for (Map.Entry<String, MutatedFile> file : files.entrySet()) {
            String source = file.getValue().source != null ? file.getValue().source
                    : String.join("\n", file.getValue().madeUp);
            json.append(separator).append(quoted(file.getKey())).append(":{\"language\":")
                    .append(quoted(language(file.getKey()))).append(",\"source\":").append(quoted(source))
                    .append(",\"mutants\":[").append(String.join(",", file.getValue().mutants)).append("]}");
            separator = ",";
        }
        json.append("},\"testFiles\":{");
        separator = "";
        for (Map.Entry<String, Set<String>> tests : testsOf.entrySet()) {
            json.append(separator).append(quoted(tests.getKey())).append(":{\"tests\":[");
            separator = "";
            for (String test : tests.getValue()) {
                json.append(separator).append("{\"id\":").append(quoted(test)).append(",\"name\":")
                        .append(quoted(test.substring(test.indexOf('#') + 1))).append('}');
                separator = ",";
            }
            json.append("]}");
            separator = ",";
        }
        return json.append("}}").toString();
    }

    /**
     * A page that needs no other file, so that it can be opened from the disk and kept as an artifact of the
     * build.
     *
     * @param script the web component, or {@code null} for a page that loads it from the network
     */
    public static String html(String json, String script) {
        return "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>Mutation testing report</title>\n"
                + (script == null ? "<script src=\"" + SCRIPT_ELSEWHERE + "\"></script>\n"
                        : "<script>\n" + script.replace("</script", "<\\/script") + "\n</script>\n")
                + "</head>\n<body>\n"
                + "<mutation-test-report-app title-postfix=\"Mutation testing report\"></mutation-test-report-app>\n"
                + "<script>\ndocument.querySelector('mutation-test-report-app').report = " + json + ";\n</script>\n"
                + "</body>\n</html>\n";
    }

    private static void remember(String test, Map<String, Set<String>> testsOf) {
        int method = test.indexOf('#');
        if (method > 0) {
            testsOf.computeIfAbsent(test.substring(0, method), testClass -> new TreeSet<>()).add(test);
        }
    }

    private static void position(StringBuilder json, int startLine, int startColumn, int endLine, int endColumn) {
        json.append(",\"location\":{\"start\":{\"line\":").append(startLine).append(",\"column\":").append(startColumn)
                .append("},\"end\":{\"line\":").append(endLine).append(",\"column\":").append(endColumn).append("}}");
    }

    private static String status(Status status) {
        return switch (status) {
            case KILLED -> "Killed";
            case TIMED_OUT -> "Timeout";
            case SURVIVED -> "Survived";
            case NO_COVERAGE -> "NoCoverage";
            case NOT_RUN -> "Pending";
            case UNDECIDED -> "RuntimeError";
            case NOT_SWITCHED, SUPPRESSED, LIKELY_EQUIVALENT -> "Ignored";
        };
    }

    private static String reason(Entry entry) {
        return switch (entry.status()) {
            case TIMED_OUT -> entry.detail() + " did not end in time.";
            case UNDECIDED -> "Not decided: " + entry.detail() + " also fails without a mutant.";
            case NOT_RUN -> "The run was at its limit of mutants or of time.";
            case NOT_SWITCHED -> "Not switched: " + MutationReport.reason(entry.detail()) + ".";
            case SUPPRESSED -> "Suppressed: " + entry.detail();
            case LIKELY_EQUIVALENT -> "Likely equivalent: " + entry.detail();
            default -> null;
        };
    }

    private static String madeUpLine(Mutant mutant) {
        return mutant.parameterIndex() == ActiveMutant.ON_CONFIG
                ? mutant.className() + "." + mutant.methodName() + ".policy=" + mutant.annotation()
                : "// " + mutant.name();
    }

    private static String fileNamedAfter(Mutant mutant) {
        if (mutant.parameterIndex() == ActiveMutant.ON_CONFIG) {
            return "application.properties";
        }
        int nested = mutant.className().indexOf('$');
        return (nested < 0 ? mutant.className() : mutant.className().substring(0, nested)).replace('.', '/') + ".java";
    }

    private static String language(String file) {
        return file.endsWith(".kt") ? "kotlin"
                : file.endsWith(".scala") ? "scala"
                        : file.endsWith(".java") ? "java"
                                : "properties";
    }

    /**
     * A JSON string that can also be written into a script element of a page.
     */
    private static String quoted(String text) {
        StringBuilder json = new StringBuilder("\"");
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            switch (character) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (character < ' ' || character == '<' || character == '\u2028' || character == '\u2029') {
                        json.append(String.format("\\u%04x", (int) character));
                    } else {
                        json.append(character);
                    }
                }
            }
        }
        return json.append('"').toString();
    }
}
