package io.quarkiverse.mutationtesting.deployment;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.Set;

import jakarta.validation.constraints.NotNull;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.Indexer;

import io.quarkus.hibernate.validator.spi.BeanValidationAnnotationsBuildItem;

/**
 * Which annotations are constraints: the ones of Jakarta Validation, and the ones that Hibernate Validator found,
 * which are its own and the ones that the application or one of its dependencies defines.
 */
final class KnownConstraints {

    private static final String JAKARTA_PACKAGE = NotNull.class.getPackageName();

    private final Set<DotName> found;
    private final IndexView index;

    private KnownConstraints(Set<DotName> found, IndexView index) {
        this.found = found;
        this.index = index;
    }

    /**
     * Only the constraints of Jakarta Validation, for an application without Hibernate Validator.
     */
    static KnownConstraints ofJakartaValidation() {
        return new KnownConstraints(Set.of(), IndexView.empty());
    }

    /**
     * @param index where the class of a constraint is looked up before its class file is read
     */
    static KnownConstraints of(Set<DotName> found, IndexView index) {
        return new KnownConstraints(found, index);
    }

    static KnownConstraints of(Optional<BeanValidationAnnotationsBuildItem> found, IndexView index) {
        return found.map(annotations -> of(annotations.getConstraintAnnotations(), index))
                .orElseGet(KnownConstraints::ofJakartaValidation);
    }

    boolean isConstraint(DotName annotation) {
        return JAKARTA_PACKAGE.equals(annotation.packagePrefix()) || found.contains(annotation);
    }

    /**
     * Whether the constraint carries other constraints, as one for a code that is {@code @NotBlank} and has a
     * {@code @Size}.
     * A violation then names one of those and not the constraint itself, so that taking the constraint away
     * cannot be told from taking away the same one written next to it. A constraint whose class cannot be read
     * counts as one of these.
     */
    boolean isMadeOfOthers(DotName constraint) {
        if (JAKARTA_PACKAGE.equals(constraint.packagePrefix())) {
            return false;
        }
        ClassInfo declared = classOf(constraint);
        if (declared == null) {
            return true;
        }
        for (AnnotationInstance annotation : declared.declaredAnnotations()) {
            if (isConstraint(annotation.name())) {
                return true;
            }
        }
        return false;
    }

    private ClassInfo classOf(DotName constraint) {
        ClassInfo indexed = index.getClassByName(constraint);
        if (indexed != null) {
            return indexed;
        }
        String resource = constraint.toString().replace('.', '/') + ".class";
        try (InputStream classFile = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            if (classFile == null) {
                return null;
            }
            Indexer indexer = new Indexer();
            indexer.index(classFile);
            return indexer.complete().getClassByName(constraint);
        } catch (IOException e) {
            return null;
        }
    }
}
