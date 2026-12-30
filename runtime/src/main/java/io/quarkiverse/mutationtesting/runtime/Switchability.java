package io.quarkiverse.mutationtesting.runtime;

/**
 * Whether a mutant can be switched on at run time with the same result as removing the annotation from the
 * class file, and if not, why.
 */
public enum Switchability {

    SWITCHABLE(""),

    /**
     * There is no switch for this annotation in this place.
     */
    NO_SWITCH_FOR_ANNOTATION("there is no switch for this annotation in this place"),

    /**
     * The class has an annotation of the same kind, which would apply once the one of the method is gone and
     * which the switch cannot apply: a security annotation that asks for a permission, or an interceptor binding
     * with other values.
     */
    SAME_KIND_ON_CLASS("the class has an annotation of the same kind"),

    /**
     * The constraint carries other constraints, as one for a code that is {@code @NotBlank} and has a
     * {@code @Size}. A violation names one of those, so it cannot be told from the one of the same constraint written next to
     * it.
     */
    MADE_OF_OTHER_CONSTRAINTS("the constraint is made of other constraints, and a violation names one of those"),

    /**
     * The class is a WebSockets Next endpoint with an id of its own. Its security annotation is checked once, when
     * the connection is opened, by a check that WebSockets Next keeps by that id and not by the name of the class.
     */
    CHECKED_ON_THE_UPGRADE("WebSockets Next checks it when the connection is opened, by the id that the endpoint"
            + " gives itself");

    private final String reason;

    Switchability(String reason) {
        this.reason = reason;
    }

    /**
     * Why the mutant is not switched, as the end of a sentence for the person who reads the report.
     */
    public String reason() {
        return reason;
    }
}
