package io.quarkiverse.mutationtesting.deployment;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.ConfigProvider;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationTransformation;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;

import io.quarkiverse.mutationtesting.runtime.ElementsReport;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationRun;
import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;
import io.quarkiverse.mutationtesting.runtime.PitXmlReport;
import io.quarkiverse.mutationtesting.runtime.RequestTargetProbe;
import io.quarkiverse.mutationtesting.runtime.RunLimit;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkiverse.mutationtesting.runtime.SwitchableHttpPermissionPolicy;
import io.quarkiverse.mutationtesting.runtime.SwitchableInterceptorChain;
import io.quarkiverse.mutationtesting.runtime.SwitchableMethodBody;
import io.quarkiverse.mutationtesting.runtime.SwitchableMethodBodyInterceptor;
import io.quarkiverse.mutationtesting.runtime.SwitchableSecurityCheckStorage;
import io.quarkiverse.mutationtesting.runtime.SwitchableTransactionInnerInterceptor;
import io.quarkiverse.mutationtesting.runtime.SwitchableTransactionOuterInterceptor;
import io.quarkiverse.mutationtesting.runtime.SwitchableTransactional;
import io.quarkiverse.mutationtesting.runtime.SwitchableUpgradeChecks;
import io.quarkiverse.mutationtesting.runtime.SwitchableValidator;
import io.quarkiverse.mutationtesting.runtime.TestTimeout;
import io.quarkiverse.mutationtesting.runtime.Thresholds;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.AnnotationsTransformerBuildItem;
import io.quarkus.arc.deployment.BeanDiscoveryFinishedBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem;
import io.quarkus.arc.impl.InterceptedMethodMetadata;
import io.quarkus.arc.impl.InvocationContexts;
import io.quarkus.arc.processor.BeanInfo;
import io.quarkus.arc.processor.InterceptorInfo;
import io.quarkus.deployment.ApplicationArchive;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.IsTest;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.builditem.BytecodeTransformerBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.pkg.builditem.OutputTargetBuildItem;
import io.quarkus.hibernate.validator.spi.BeanValidationAnnotationsBuildItem;
import io.quarkus.resteasy.reactive.spi.ContainerResponseFilterBuildItem;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.security.spi.ClassSecurityCheckStorageBuildItem;
import io.quarkus.security.spi.RegisterClassSecurityCheckBuildItem;
import io.quarkus.security.spi.runtime.SecurityCheck;
import io.smallrye.classfile.Annotation;
import io.smallrye.classfile.AnnotationElement;
import io.smallrye.classfile.Attributes;
import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.ClassModel;
import io.smallrye.classfile.ClassTransform;
import io.smallrye.classfile.CodeBuilder;
import io.smallrye.classfile.CodeElement;
import io.smallrye.classfile.CodeTransform;
import io.smallrye.classfile.MethodModel;
import io.smallrye.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import io.smallrye.classfile.extras.reflect.AccessFlag;
import io.smallrye.common.annotation.Identifier;

class MutationTestingProcessor {

    private static final String FEATURE = "mutation-testing";
    private static final ClassDesc MUTATION_RUN = ClassDesc.ofDescriptor(MutationRun.class.descriptorString());
    private static final ClassDesc SWITCHABLE_HTTP_PERMISSION_POLICY = ClassDesc
            .ofDescriptor(SwitchableHttpPermissionPolicy.class.descriptorString());
    private static final String SECURITY_HTTP_UPGRADE_CHECK = "io.quarkus.websockets.next.runtime.SecurityHttpUpgradeCheck";

    private static final String ABSTRACT_PATH_MATCHING_POLICY = "io.quarkus.vertx.http.runtime.security.AbstractPathMatchingHttpSecurityPolicy";
    private static final Set<String> METHODS_THAT_READ_THE_PERMISSIONS = Set.of("checkPermissions", "getAuthMechanisms");
    private static final MethodTypeDesc HTTP_PERMISSION_POLICY_IN_FORCE = MethodTypeDesc.ofDescriptor(
            "(Ljava/lang/Object;Lio/vertx/ext/web/RoutingContext;)Ljava/lang/Object;");
    private static final ClassDesc INTERCEPTED_METHOD_METADATA = ClassDesc
            .ofDescriptor(InterceptedMethodMetadata.class.descriptorString());
    private static final ClassDesc SWITCHABLE_INTERCEPTOR_CHAIN = ClassDesc
            .ofDescriptor(SwitchableInterceptorChain.class.descriptorString());
    private static final MethodTypeDesc PERFORM_AROUND_INVOKE = MethodTypeDesc.of(
            ClassDesc.ofDescriptor(Object.class.descriptorString()),
            ClassDesc.ofDescriptor(Object.class.descriptorString()),
            ClassDesc.ofDescriptor(Object[].class.descriptorString()),
            INTERCEPTED_METHOD_METADATA);
    private static final MethodTypeDesc INTERCEPTOR_CHAIN_FILTER = MethodTypeDesc.of(
            INTERCEPTED_METHOD_METADATA,
            INTERCEPTED_METHOD_METADATA);

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    @BuildStep(onlyIf = { IsTest.class, MutantsRun.OrFollowsChanges.class })
    void reportRequestTargetsToTestTracing(Capabilities capabilities,
            BuildProducer<ContainerResponseFilterBuildItem> responseFilters) {
        if (capabilities.isPresent(Capability.REST)) {
            responseFilters.produce(new ContainerResponseFilterBuildItem.Builder(RequestTargetProbe.class.getName()).build());
        }
    }

    @BuildStep(onlyIf = { IsTest.class, MutantsRun.class })
    void makeSecurityChecksSwitchable(Capabilities capabilities,
            BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformers) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            additionalBeans.produce(AdditionalBeanBuildItem.builder().setUnremovable()
                    .addBeanClass(SwitchableSecurityCheckStorage.class).build());
            if (capabilities.isPresent(Capability.VERTX_HTTP)) {
                bytecodeTransformers.produce(new BytecodeTransformerBuildItem.Builder()
                        .setClassToTransform(ABSTRACT_PATH_MATCHING_POLICY)
                        .setInputTransformer((className, original) -> withSwitchableHttpPermission(original))
                        .build());
            }
        }
    }

    /**
     * WebSockets Next checks the security annotation of the class of an endpoint when the connection is opened,
     * with checks that it gets from the build and keeps to itself. The constructor that receives them is made
     * to wrap them, so that the mutant of that annotation can be tried.
     */
    @BuildStep(onlyIf = { IsTest.class, MutantsRun.class })
    void makeUpgradeChecksSwitchable(Capabilities capabilities,
            BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformers) {
        if (capabilities.isPresent(Capability.SECURITY) && capabilities.isPresent(Capability.WEBSOCKETS_NEXT)) {
            bytecodeTransformers.produce(new BytecodeTransformerBuildItem.Builder()
                    .setClassToTransform(SECURITY_HTTP_UPGRADE_CHECK)
                    .setInputTransformer((className, original) -> withSwitchableUpgradeChecks(original))
                    .build());
        }
    }

    static byte[] withSwitchableUpgradeChecks(byte[] original) {
        ClassFile classFile = ClassFile.of();
        ClassModel model = classFile.parse(original);
        boolean takesTheChecks = false;
        for (MethodModel method : model.methods()) {
            takesTheChecks |= isTheConstructorThatTakesTheChecks(method);
        }
        if (!takesTheChecks) {
            throw new IllegalStateException(SECURITY_HTTP_UPGRADE_CHECK + " has no constructor with the checks of"
                    + " the endpoints as its second parameter, so this version of Quarkus needs another way to"
                    + " switch them. Please report it to quarkus-mutation-testing.");
        }
        return classFile.transformClass(model, ClassTransform.transformingMethodBodies(
                MutationTestingProcessor::isTheConstructorThatTakesTheChecks,
                new CodeTransform() {
                    @Override
                    public void atStart(CodeBuilder builder) {
                        builder.aload(2)
                                .invokestatic(ClassDesc.of(SwitchableUpgradeChecks.class.getName()), "of",
                                        MethodTypeDesc.of(ConstantDescs.CD_Map, ConstantDescs.CD_Map))
                                .astore(2);
                    }

                    @Override
                    public void accept(CodeBuilder builder, CodeElement element) {
                        builder.with(element);
                    }
                }));
    }

    private static boolean isTheConstructorThatTakesTheChecks(MethodModel method) {
        MethodTypeDesc type = method.methodTypeSymbol();
        return method.methodName().equalsString("<init>") && type.parameterCount() > 1
                && type.parameterType(0).equals(ConstantDescs.CD_String)
                && type.parameterType(1).equals(ConstantDescs.CD_Map);
    }

    /**
     * Makes the policy run the methods that read its permissions on the policy that is in force, by replacing
     * {@code this} at the start of each of them.
     */
    private static byte[] withSwitchableHttpPermission(byte[] original) {
        ClassFile classFile = ClassFile.of();
        ClassModel model = classFile.parse(original);
        return classFile.transformClass(model, ClassTransform.transformingMethodBodies(
                method -> METHODS_THAT_READ_THE_PERMISSIONS.contains(method.methodName().stringValue())
                        && !method.flags().has(AccessFlag.STATIC),
                new CodeTransform() {
                    @Override
                    public void atStart(CodeBuilder builder) {
                        builder.aload(0)
                                .aload(1)
                                .invokestatic(SWITCHABLE_HTTP_PERMISSION_POLICY, "inForce",
                                        HTTP_PERMISSION_POLICY_IN_FORCE)
                                .checkcast(ClassDesc.of(ABSTRACT_PATH_MATCHING_POLICY))
                                .astore(0);
                    }

                    @Override
                    public void accept(CodeBuilder builder, CodeElement element) {
                        builder.with(element);
                    }
                }));
    }

    /**
     * Asks Quarkus for the check of the security annotation of each class, which it otherwise builds only for
     * the methods that have no security annotation of their own.
     */
    @BuildStep(onlyIf = { IsTest.class, MutantsRun.class })
    void askForTheSecurityChecksOfClasses(Capabilities capabilities, ApplicationArchivesBuildItem archives,
            BuildProducer<RegisterClassSecurityCheckBuildItem> checksOfClasses) {
        if (!capabilities.isPresent(Capability.SECURITY)) {
            return;
        }
        for (AnnotationInstance annotation : ClassSecurity.checkedWithoutTheMethod(MutatedArchives.of(archives).index())) {
            checksOfClasses.produce(new RegisterClassSecurityCheckBuildItem(annotation.target().asClass().name(), annotation));
        }
    }

    /**
     * Hands the checks of the classes to the switch, which applies the one of the class of a method while the
     * mutant that removes the security annotation of that method is active.
     */
    @BuildStep(onlyIf = { IsTest.class, MutantsRun.class })
    void applyTheSecurityCheckOfTheClassWithoutTheOneOfTheMethod(Capabilities capabilities,
            ApplicationArchivesBuildItem archives, Optional<ClassSecurityCheckStorageBuildItem> checksOfClasses,
            BuildProducer<SyntheticBeanBuildItem> syntheticBeans) {
        if (!capabilities.isPresent(Capability.SECURITY)) {
            return;
        }
        Set<DotName> registeredClasses = new HashSet<>();
        for (AnnotationInstance annotation : ClassSecurity.checkedWithoutTheMethod(MutatedArchives.of(archives).index())) {
            DotName className = annotation.target().asClass().name();
            if (!registeredClasses.add(className)) {
                continue;
            }
            Object check = checksOfClasses.map(checks -> checks.getSecurityCheck(className)).orElse(null);
            if (check == null) {
                throw new IllegalStateException("Quarkus did not build the security check of @" + annotation.name()
                        + " on " + className + ", which the mutants of the methods of that class need");
            }
            syntheticBeans.produce(SyntheticBeanBuildItem.configure(SecurityCheck.class).scope(Singleton.class)
                    .unremovable().addQualifier().annotation(Identifier.class).addValue("value", className.toString())
                    .done().runtimeProxy(check).done());
        }
    }

    @BuildStep(onlyIf = { IsTest.class, MutantsRun.class })
    void makeValidationSwitchable(Capabilities capabilities, BuildProducer<AdditionalBeanBuildItem> additionalBeans) {
        if (capabilities.isPresent(Capability.HIBERNATE_VALIDATOR)) {
            additionalBeans.produce(AdditionalBeanBuildItem.builder().setUnremovable()
                    .addBeanClass(SwitchableValidator.class).build());
        }
    }

    @BuildStep(onlyIf = { IsTest.class, MutantsRun.class })
    void makeTransactionsSwitchable(Capabilities capabilities, BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<AnnotationsTransformerBuildItem> transformers,
            BuildProducer<UnremovableBeanBuildItem> unremovableBeans) {
        if (!capabilities.isPresent(Capability.TRANSACTIONS)) {
            return;
        }
        unremovableBeans.produce(new UnremovableBeanBuildItem(new Predicate<BeanInfo>() {
            @Override
            public boolean test(BeanInfo bean) {
                return bean instanceof InterceptorInfo interceptor
                        && interceptor.getBindings().stream()
                                .anyMatch(binding -> DotNames.TRANSACTIONAL.equals(binding.name()));
            }
        }));
        additionalBeans.produce(AdditionalBeanBuildItem.builder().setUnremovable()
                .addBeanClasses(SwitchableTransactional.class, SwitchableTransactionOuterInterceptor.class,
                        SwitchableTransactionInnerInterceptor.class)
                .build());
        transformers.produce(new AnnotationsTransformerBuildItem(
                AnnotationTransformation.forMethods()
                        .whenMethod(new Predicate<MethodInfo>() {
                            @Override
                            public boolean test(MethodInfo method) {
                                return method.hasDeclaredAnnotation(DotNames.TRANSACTIONAL);
                            }
                        })
                        .transform(new Consumer<AnnotationTransformation.TransformationContext>() {
                            @Override
                            public void accept(AnnotationTransformation.TransformationContext context) {
                                context.add(AnnotationInstance.builder(DotNames.SWITCHABLE_TRANSACTIONAL).build());
                            }
                        })));
        transformers.produce(new AnnotationsTransformerBuildItem(
                AnnotationTransformation.forClasses()
                        .whenClass(clazz -> clazz.hasDeclaredAnnotation(DotNames.TRANSACTIONAL)
                                && !clazz.hasDeclaredAnnotation(DotNames.INTERCEPTOR))
                        .transform(context -> context
                                .add(AnnotationInstance.builder(DotNames.SWITCHABLE_TRANSACTIONAL).build()))));
    }

    @BuildStep(onlyIf = { IsTest.class, MutantsRun.class })
    void makeInterceptorBindingsSwitchable(BuildProducer<BytecodeTransformerBuildItem> bytecodeTransformers) {
        bytecodeTransformers.produce(new BytecodeTransformerBuildItem.Builder()
                .setClassToTransform(InvocationContexts.class.getName())
                .setInputTransformer((className, original) -> withSwitchableInterceptorChain(original))
                .build());
    }

    private static byte[] withSwitchableInterceptorChain(byte[] original) {
        ClassFile classFile = ClassFile.of();
        ClassModel model = classFile.parse(original);
        String performDescriptor = PERFORM_AROUND_INVOKE.descriptorString();
        return classFile.transformClass(model, ClassTransform.transformingMethodBodies(
                method -> method.methodName().equalsString("performAroundInvoke")
                        && method.methodType().equalsString(performDescriptor),
                new CodeTransform() {
                    @Override
                    public void atStart(CodeBuilder builder) {
                        builder.aload(2)
                                .invokestatic(SWITCHABLE_INTERCEPTOR_CHAIN, "filter", INTERCEPTOR_CHAIN_FILTER)
                                .astore(2);
                    }

                    @Override
                    public void accept(CodeBuilder builder, CodeElement element) {
                        builder.with(element);
                    }
                }));
    }

    @BuildStep(onlyIf = { IsTest.class, MutantsRun.class })
    void makeMethodBodiesSwitchable(MutationTestingBuildTimeConfig config, ApplicationArchivesBuildItem archives,
            BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<AnnotationsTransformerBuildItem> transformers) {
        if (!config.mutators().methodBody()) {
            return;
        }
        IndexView index = MutatedArchives.of(archives).index();
        MutantSelection selection = MutantSelection.of(config);
        additionalBeans.produce(AdditionalBeanBuildItem.builder().setUnremovable()
                .addBeanClasses(SwitchableMethodBody.class, SwitchableMethodBodyInterceptor.class)
                .build());
        transformers.produce(new AnnotationsTransformerBuildItem(
                AnnotationTransformation.forClasses()
                        .whenClass(clazz -> MethodBodyDiscovery.isEligibleBeanClass(clazz)
                                && index.getClassByName(clazz.name()) != null
                                && !MutantDiscovery.isPartOfATestClass(index, clazz)
                                && selection.selects(clazz.name().toString()))
                        .transform(context -> context
                                .add(AnnotationInstance.builder(DotNames.SWITCHABLE_METHOD_BODY).build()))));
    }

    /**
     * Lists the mutants of the application for the tests and marks every {@code @QuarkusTest} class, or
     * annotation that carries it, so that JUnit repeats the class for the mutants that its tests reach.
     */
    @BuildStep(onlyIf = IsTest.class)
    void repeatTestClassesForTheMutants(MutationTestingBuildTimeConfig config, Capabilities capabilities,
            ApplicationArchivesBuildItem archives, CombinedIndexBuildItem combinedIndex,
            BeanDiscoveryFinishedBuildItem beanDiscovery, ValidationPhaseBuildItem validationPhase,
            OutputTargetBuildItem outputTarget, Optional<BeanValidationAnnotationsBuildItem> constraints,
            BuildProducer<GeneratedResourceBuildItem> resources,
            BuildProducer<BytecodeTransformerBuildItem> transformers) {
        if (!config.enabled()) {
            return;
        }
        Path projectDirectory = outputTarget.getOutputDirectory().toAbsolutePath().getParent();
        MutatedArchives mutated = MutatedArchives.of(archives);
        MutantSelection selection = MutantSelection.of(config, mutated.moduleDirectories(projectDirectory));
        Map<Mutant, Switchability> mutants = MutantDiscovery.mutants(mutated.index(), selection,
                KnownConstraints.of(constraints, combinedIndex.getIndex()));
        mutants.putAll(InterceptorBindingDiscovery.mutants(mutated.index(), validationPhase.getContext(), selection));
        mutants.putAll(MethodBodyDiscovery.mutants(mutated.index(), beanDiscovery.getBeans(), selection));
        if (config.mutators().security() && capabilities.isPresent(Capability.VERTX_HTTP)) {
            mutants.putAll(HttpPermissionDiscovery.mutants(ConfigProvider.getConfig()));
        }
        Map<Mutant, String> suppressed = MutantSuppressions.find(mutated.index(), mutants.keySet(), config);
        resources.produce(new GeneratedResourceBuildItem(MutationReport.MUTANTS_RESOURCE,
                String.join("\n", MutationReport.lines(MutationReport.of(mutants, suppressed).entries()))
                        .getBytes(StandardCharsets.UTF_8)));

        int maxMutants = config.maxMutants().orElse(RunLimit.NONE);
        if (config.maxMutants().isPresent() && maxMutants < 0) {
            throw new ConfigurationException("quarkus.mutation-testing.max-mutants must not be negative, but was: "
                    + maxMutants);
        }
        RunLimit limit = new RunLimit(maxMutants,
                config.timeBudget().map(Duration::toMillis).orElse((long) RunLimit.NONE));
        if (config.timeoutFactor() < 0 || config.timeoutConstant().isNegative()) {
            throw new ConfigurationException("quarkus.mutation-testing.timeout-factor and"
                    + " quarkus.mutation-testing.timeout-constant must not be negative, but were: "
                    + config.timeoutFactor() + " and " + config.timeoutConstant());
        }
        TestTimeout timeout = new TestTimeout(config.timeoutFactor(), config.timeoutConstant().toMillis());
        int failUnder = config.failUnder().orElse(Thresholds.NONE);
        if (config.failUnder().isPresent() && (failUnder < 0 || failUnder > 100)) {
            throw new ConfigurationException("quarkus.mutation-testing.fail-under must be from 0 to 100, but was: "
                    + failUnder);
        }
        Thresholds thresholds = new Thresholds(failUnder, config.failOnUncovered());
        Path reportDirectory = reportDirectory(config, outputTarget);
        String report = reportDirectory.resolve("mutations.tsv").toString();
        String pitXml = config.report().pitXml()
                .map(path -> outputTarget.getOutputDirectory().resolve(path).toAbsolutePath().toString())
                .orElse("");
        String reportFormats = config.report().formats().stream()
                .map(format -> format.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(","));
        String nonRepeatableTests = config.nonRepeatableTests().name().toLowerCase(Locale.ROOT);
        boolean confirmKills = config.confirmKills();
        boolean repeatEveryTest = config.repeatedTests() == MutationTestingBuildTimeConfig.RepeatedTests.ALL;
        try {
            Files.createDirectories(reportDirectory);
            Files.write(reportDirectory.resolve(PitXmlReport.SOURCES_FILE),
                    MutantSources.lines(mutants.keySet(), mutated::classFile));
            List<MutationTestingBuildTimeConfig.ReportFormat> formats = config.report().formats();
            boolean page = formats.contains(MutationTestingBuildTimeConfig.ReportFormat.HTML);
            if (page || formats.contains(MutationTestingBuildTimeConfig.ReportFormat.JSON)) {
                Files.write(reportDirectory.resolve(ElementsReport.LOCATIONS_FILE), MutantLocations.lines(
                        mutants.keySet(), mutated::classFile, projectDirectory,
                        mutated.sourceDirectories(projectDirectory)));
            }
            if (page) {
                copyTheWebComponentTo(reportDirectory.resolve(ElementsReport.SCRIPT_FILE));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write where the mutants are to " + reportDirectory, e);
        }
        List<ClassInfo> marked = new ArrayList<>();
        for (AnnotationInstance quarkusTest : combinedIndex.getIndex().getAnnotations(DotNames.QUARKUS_TEST)) {
            if (quarkusTest.target().kind() == AnnotationTarget.Kind.CLASS
                    && ClassPatterns.select(config.includeTests().orElse(List.of()),
                            config.excludeTests().orElse(List.of()), quarkusTest.target().asClass().name().toString())) {
                marked.add(quarkusTest.target().asClass());
            }
        }
        int testClasses = RepeatedTestClasses.count(combinedIndex.getIndex(), marked,
                DotNames.QUARKUS_INTEGRATION_TEST);
        for (ClassInfo type : marked) {
            String testClass = type.name().toString();
            transformers.produce(new BytecodeTransformerBuildItem.Builder()
                    .setClassToTransform(testClass)
                    .setInputTransformer((className, original) -> withMutationRun(original, report, limit, timeout,
                            thresholds, pitXml, config.markLikelyEquivalent(), reportFormats, nonRepeatableTests, confirmKills,
                            repeatEveryTest, testClasses))
                    .build());
        }
    }

    /**
     * The page of the report has the component in it, and the test JVM that writes the page does not have
     * the jar that it comes in.
     */
    private static void copyTheWebComponentTo(Path file) throws IOException {
        try (InputStream script = MutationTestingProcessor.class.getClassLoader()
                .getResourceAsStream("elements/" + ElementsReport.SCRIPT_FILE)) {
            if (script != null) {
                Files.copy(script, file, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    static Path reportDirectory(MutationTestingBuildTimeConfig config, OutputTargetBuildItem outputTarget) {
        return outputTarget.getOutputDirectory().resolve(config.report().directory()).toAbsolutePath();
    }

    static byte[] classFile(ApplicationArchive archive, String className) {
        return archive.apply(tree -> {
            Path file = tree.getPath(className.replace('.', '/') + ".class");
            try {
                return file == null ? null : Files.readAllBytes(file);
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read the class file of " + className, e);
            }
        });
    }

    private static byte[] withMutationRun(byte[] original, String report, RunLimit limit, TestTimeout timeout,
            Thresholds thresholds, String pitXml, boolean markLikelyEquivalent, String reportFormats, String nonRepeatableTests,
            boolean confirmKills, boolean repeatEveryTest, int testClasses) {
        ClassFile classFile = ClassFile.of();
        ClassModel model = classFile.parse(original);
        List<Annotation> annotations = new ArrayList<>(model.findAttribute(Attributes.runtimeVisibleAnnotations())
                .map(RuntimeVisibleAnnotationsAttribute::annotations).orElse(List.of()));
        annotations.add(Annotation.of(MUTATION_RUN, AnnotationElement.ofString("report", report),
                AnnotationElement.ofInt("maxMutants", limit.maxMutants()),
                AnnotationElement.ofLong("timeBudgetMillis", limit.timeBudgetMillis()),
                AnnotationElement.ofDouble("timeoutFactor", timeout.factor()),
                AnnotationElement.ofLong("timeoutConstantMillis", timeout.constantMillis()),
                AnnotationElement.ofInt("failUnder", thresholds.failUnder()),
                AnnotationElement.ofBoolean("failOnUncovered", thresholds.failOnUncovered()),
                AnnotationElement.ofString("pitXml", pitXml),
                AnnotationElement.ofBoolean("markLikelyEquivalent", markLikelyEquivalent),
                AnnotationElement.ofString("reportFormats", reportFormats),
                AnnotationElement.ofString("nonRepeatableTests", nonRepeatableTests),
                AnnotationElement.ofBoolean("confirmKills", confirmKills),
                AnnotationElement.ofBoolean("repeatEveryTest", repeatEveryTest),
                AnnotationElement.ofInt("testClasses", testClasses)));
        return classFile.transformClass(model, ClassTransform
                .dropping(element -> element instanceof RuntimeVisibleAnnotationsAttribute)
                .andThen(ClassTransform.endHandler(builder -> builder
                        .with(RuntimeVisibleAnnotationsAttribute.of(annotations)))));
    }
}
