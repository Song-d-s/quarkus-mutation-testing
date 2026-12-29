package io.quarkiverse.mutationtesting.runtime;

/**
 * One annotation removed from one method, parameter, class, or field.
 *
 * @param className the binary name of the class that declares the method or field
 * @param methodName the method name, {@code ""} for a class annotation, or the field name for a field annotation
 * @param methodDescriptor the descriptor of the method, {@code ""} for a class, or field type descriptor for a field
 * @param annotation the fully qualified name of the removed annotation
 * @param parameterIndex the index of the parameter, {@link ActiveMutant#ON_METHOD}, {@link ActiveMutant#ON_CLASS}, or
 *        {@link ActiveMutant#ON_FIELD}
 * @param overloaded whether the class has another method with the same name, so that the name of the mutant and
 *        the target of its coverage need the parameter types to mean this method only
 */
public record Mutant(String className, String methodName, String methodDescriptor, String annotation,
        int parameterIndex, boolean overloaded) {

    public Mutant(String className, String methodName, String methodDescriptor, String annotation,
            int parameterIndex) {
        this(className, methodName, methodDescriptor, annotation, parameterIndex, false);
    }

    /**
     * The target the way {@link MutantCoverage} names it when it records that a test reached it.
     */
    public String method() {
        if (parameterIndex == ActiveMutant.ON_CLASS) {
            return className;
        }
        if (parameterIndex == ActiveMutant.ON_FIELD) {
            return className + "#" + methodName + "@field";
        }
        if (parameterIndex == ActiveMutant.ON_CONFIG) {
            return className + "." + methodName;
        }
        return className + "#" + methodName + (overloaded ? "(" + parameterTypes() + ")" : "");
    }

    /**
     * The types of the parameters of the method the way {@link ActiveMutant} and {@link MutantCoverage} write
     * them, separated by commas. Only a mutant of a method or of one of its parameters has them, and the others
     * have none.
     */
    public String parameterTypes() {
        return methodDescriptor.startsWith("(") ? String.join(",", ActiveMutant.parameterTypesOf(methodDescriptor)) : "";
    }

    /**
     * The name {@link ActiveMutant} reads to switch this mutant on.
     */
    public String name() {
        if (parameterIndex == ActiveMutant.ON_CLASS) {
            return className + ":" + annotation;
        }
        if (parameterIndex == ActiveMutant.ON_FIELD) {
            return className + "#" + methodName + ":" + annotation + "@field";
        }
        if (parameterIndex == ActiveMutant.ON_CONFIG) {
            return className + "." + methodName + ":" + annotation;
        }
        boolean methodTarget = parameterIndex == ActiveMutant.ON_METHOD
                || parameterIndex == ActiveMutant.ON_METHOD_BODY;
        return method() + ":" + annotation + (methodTarget ? "" : "@" + parameterIndex);
    }
}
