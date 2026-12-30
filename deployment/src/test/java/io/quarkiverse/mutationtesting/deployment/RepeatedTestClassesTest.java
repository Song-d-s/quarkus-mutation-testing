package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.junit.jupiter.api.Test;

class RepeatedTestClassesTest {

    @Test
    void theClassesThatJUnitRunsAreCountedAndNotTheOnesThatAreMarked() throws IOException {
        Index index = Index.of(Marked.class, Base.class, First.class, Second.class, WithTheAnnotation.class,
                Plain.class, AgainstThePackagedApplication.class);

        assertThat(RepeatedTestClasses.count(index,
                List.of(index.getClassByName(Base.class), index.getClassByName(Marked.class),
                        index.getClassByName(Plain.class)),
                DotName.createSimple(Packaged.class))).isEqualTo(4);
    }

    @Retention(RetentionPolicy.RUNTIME)
    @interface Marked {
    }

    @Retention(RetentionPolicy.RUNTIME)
    @interface Packaged {
    }

    @Packaged
    static class AgainstThePackagedApplication extends Plain {
    }

    abstract static class Base {
    }

    static class First extends Base {
    }

    static class Second extends First {
    }

    @Marked
    static class WithTheAnnotation {
    }

    static class Plain {
    }
}
