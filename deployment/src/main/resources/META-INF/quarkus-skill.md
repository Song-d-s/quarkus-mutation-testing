### What a Mutant Is

- A mutant is the application with one annotation taken away that Quarkus reads while it builds the application: `@RolesAllowed`, `@DenyAll`, `@Authenticated`, `@PermissionsAllowed`, `@Transactional`, `@Valid`, a constraint of `jakarta.validation.constraints`, or a CDI interceptor binding.
- `@Valid` or a constraint on a type argument, as in `List<@NotBlank String>`, is a mutant of its own. Its name has the indexes of the type arguments after the annotation, as in `TagService#count:jakarta.validation.constraints.NotBlank<0>@0`. The test that kills it passes a container with one element that is not valid.
- `@RolesAllowed` has a second mutant, `roles-allowed(authenticated)`, which lets any user that is logged in pass. The test that kills it calls with a user of another role and expects `403`.
- A test that fails with the mutant and passes without it kills the mutant, which shows that the tests check that annotation. When every test still passes, nothing would notice the day the annotation is removed by mistake.

### Running the Mutants

- There is no separate goal or task. The mutants run inside the normal run of the tests: `mvn test -Dquarkus.mutation-testing.enabled=true`, or `QUARKUS_MUTATION_TESTING_ENABLED=true ./gradlew test`.
- Only `@QuarkusTest` classes are repeated for the mutants, in the same application, without starting it again.
- The run ends with a summary, and writes one line for every mutant to `target/mutation-testing/mutations.tsv` (`build/mutation-testing/mutations.tsv` with Gradle).
- `quarkus.mutation-testing.report.formats=console,xml,html` also writes `mutations.html`, a page that shows the mutants in the sources. `json` writes the same report as `mutations.json`.
- Keep a run short with `quarkus.mutation-testing.scope=changed` (only the classes that changed against the default branch), `quarkus.mutation-testing.max-mutants` or `quarkus.mutation-testing.time-budget`.

### What Each Result Asks For

- `SURVIVED`: tests reach the method and all of them pass without the annotation. Add the case the annotation exists for: a caller with another role that gets `403`, a blank value that is rejected, a failure that has to roll back. The summary names the test classes that reach the method, which is where the case probably belongs.
- `NO_COVERAGE`: no test calls the method. Write a test for the method first.
- `UNDECIDED`: the test that reaches the method also fails without a mutant when it runs a second time in the same application, so it decides nothing. Make it repeatable: most often it depends on data that an earlier run left behind. `non-repeatable-tests.txt` next to the report lists these tests.
- `NOT_RUN`: the run was at `max-mutants` or `time-budget` before the mutant was tried. Raise the limit or run it on its own.
- `TIMED_OUT`: a test did not end in time with the mutant and was stopped. It counts as killed. `quarkus.mutation-testing.timeout-factor=0` switches the limit off, as for a test in a debugger.
- `KILLED`, `NOT_SWITCHED`, `SUPPRESSED` and `LIKELY_EQUIVALENT` need no test.

### Working With the Dev MCP Tools

In dev mode, go through one mutant at a time:

1. `getMutants` lists the mutants with the result of the last run. Pick one that is `SURVIVED` or `NO_COVERAGE`.
2. `getMutantDetails` with the name of the mutant returns the source location of the method, the annotation that is removed and the test classes that reach it.
3. Write the missing test in one of those test classes, and see that it passes without a mutant.
4. `runMutant` with the same name runs the tests with that mutant only. The result has to be `KILLED`, with the new test named as the one that killed it.

`runMutants` runs all the tests with all the mutants, which takes much longer. Use it once at the end, not after every test.

### Common Pitfalls

- Do NOT fix a test because it fails while a mutant is active. That failure is the kill the run is looking for, it is not reported as a failure, and it does not fail the build.
- Do NOT add `@SuppressMutant` or `quarkus.mutation-testing.suppress.*` to raise the result. They are for a mutant that changes nothing for the application, and they need the reason.
- Do NOT kill a mutant with a test that asserts whatever the application returns now. Assert what the annotation is there for: the status of a caller that is not allowed, the violation of a value that is not valid, the state after a rollback.
- A test that only checks that an anonymous caller is rejected does not kill the mutant of a method when the class has a security annotation too: the one of the class still rejects that caller. Call it with a user that the class allows and the method does not.
- With the `test` scope the extension is not loaded in dev mode, so there is no page in the Dev UI and none of these tools. Use the `provided` scope with Maven, or add `quarkusDev` next to `testImplementation` with Gradle.
- All the test classes have to run in one JVM. Do NOT set `forkCount` above 1 in Surefire or `maxParallelForks` above 1 in Gradle for a run with mutants.
