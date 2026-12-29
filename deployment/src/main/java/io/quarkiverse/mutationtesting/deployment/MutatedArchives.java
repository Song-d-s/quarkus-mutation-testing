package io.quarkiverse.mutationtesting.deployment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.jboss.jandex.CompositeIndex;
import org.jboss.jandex.IndexView;

import io.quarkus.bootstrap.workspace.WorkspaceModule;
import io.quarkus.deployment.ApplicationArchive;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.maven.dependency.ResolvedDependency;

/**
 * The archives whose classes are mutated: the module that has the tests and the other modules of the same build.
 * <p>
 * A module of the build is code of the application whatever it is packaged as, a plain jar or the runtime
 * artifact of an extension. A dependency that comes from a repository is left alone.
 *
 * @param archives the module that has the tests first, then the other modules of the build
 * @param index the classes of all of them
 */
record MutatedArchives(List<ApplicationArchive> archives, IndexView index) {

    static MutatedArchives of(ApplicationArchivesBuildItem applicationArchives) {
        List<ApplicationArchive> mutated = new ArrayList<>();
        mutated.add(applicationArchives.getRootArchive());
        for (ApplicationArchive archive : applicationArchives.getArchives()) {
            ResolvedDependency dependency = archive.getResolvedDependency();
            if (dependency != null && dependency.isWorkspaceModule()) {
                mutated.add(archive);
            }
        }
        List<IndexView> indexes = new ArrayList<>();
        for (ApplicationArchive archive : mutated) {
            indexes.add(archive.getIndex());
        }
        return new MutatedArchives(List.copyOf(mutated), CompositeIndex.create(indexes));
    }

    /**
     * @return the bytes of the class, or {@code null} when none of the archives has it
     */
    byte[] classFile(String className) {
        for (ApplicationArchive archive : archives) {
            byte[] bytes = MutationTestingProcessor.classFile(archive, className);
            if (bytes != null) {
                return bytes;
            }
        }
        return null;
    }

    /**
     * The directories of the modules, for the sources that changed.
     *
     * @param projectDirectory the directory of the module that has the tests
     */
    Set<Path> moduleDirectories(Path projectDirectory) {
        Set<Path> directories = new LinkedHashSet<>();
        directories.add(projectDirectory);
        for (ApplicationArchive archive : archives) {
            ResolvedDependency dependency = archive.getResolvedDependency();
            WorkspaceModule module = dependency == null ? null : dependency.getWorkspaceModule();
            if (module != null && module.getModuleDir() != null) {
                directories.add(module.getModuleDir().toPath().toAbsolutePath());
            }
        }
        return directories;
    }
}
