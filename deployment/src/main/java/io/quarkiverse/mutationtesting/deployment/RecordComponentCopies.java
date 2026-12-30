package io.quarkiverse.mutationtesting.deployment;

import java.util.List;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.FieldInfo;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.RecordComponentInfo;

/**
 * The compiler copies the annotation of a record component to the field, to the accessor and to the parameter of
 * the canonical constructor. The source has one annotation, and the one on the field stands for it.
 */
final class RecordComponentCopies {

    private RecordComponentCopies() {
    }

    /**
     * Whether the annotation of an accessor or of a parameter of the canonical constructor is the one that the
     * field of the same component carries. A class file does not tell an accessor that the record declares from
     * one that the compiler wrote, so an annotation with other values is taken for one of its own.
     */
    static boolean isCopy(AnnotationInstance annotation) {
        AnnotationTarget target = annotation.target();
        if (target.kind() == AnnotationTarget.Kind.METHOD) {
            MethodInfo accessor = target.asMethod();
            ClassInfo declaring = accessor.declaringClass();
            if (!declaring.isRecord() || accessor.parametersCount() != 0) {
                return false;
            }
            return isOnTheField(declaring.recordComponent(accessor.name()), annotation);
        }
        if (target.kind() == AnnotationTarget.Kind.METHOD_PARAMETER) {
            MethodInfo constructor = target.asMethodParameter().method();
            ClassInfo declaring = constructor.declaringClass();
            if (!declaring.isRecord() || !constructor.equals(declaring.canonicalRecordConstructor())) {
                return false;
            }
            List<RecordComponentInfo> components = declaring.recordComponentsInDeclarationOrder();
            return isOnTheField(components.get(target.asMethodParameter().position()), annotation);
        }
        return false;
    }

    /**
     * Whether the method is the accessor of a component or the canonical constructor. Its types are the ones
     * of the components, with the annotations that the source has on a type argument, and the type of the
     * field stands for them.
     */
    static boolean hasTheTypesOfTheComponents(MethodInfo method) {
        ClassInfo declaring = method.declaringClass();
        if (!declaring.isRecord()) {
            return false;
        }
        return method.parametersCount() == 0 && declaring.recordComponent(method.name()) != null
                || method.equals(declaring.canonicalRecordConstructor());
    }

    private static boolean isOnTheField(RecordComponentInfo component, AnnotationInstance annotation) {
        FieldInfo field = component == null ? null : component.field();
        AnnotationInstance onTheField = field == null ? null : field.declaredAnnotation(annotation.name());
        return onTheField != null && onTheField.values().equals(annotation.values());
    }
}
