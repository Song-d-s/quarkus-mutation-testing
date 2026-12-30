package io.quarkiverse.mutationtesting.runtime;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.interceptor.check.AuthenticatedCheck;
import io.quarkus.security.spi.runtime.MethodDescription;
import io.quarkus.security.spi.runtime.SecurityCheck;
import io.smallrye.mutiny.Uni;

/**
 * The security checks that WebSockets Next applies when a connection to an endpoint is opened, skipped while the
 * mutant that removes the security annotation of the class of that endpoint is active.
 * <p>
 * WebSockets Next keeps these checks by the id of the endpoint, which is the name of its class unless the
 * endpoint gives itself another one. Only an endpoint with the name of its class has a mutant that is switched.
 */
public final class SwitchableUpgradeChecks {

    private SwitchableUpgradeChecks() {
    }

    /**
     * Called from the constructor of the upgrade check of WebSockets Next, in place of the checks it was given.
     */
    public static Map<String, SecurityCheck> of(Map<String, SecurityCheck> checksOfEndpoints) {
        Map<String, SecurityCheck> switchable = new HashMap<>();
        for (Map.Entry<String, SecurityCheck> check : checksOfEndpoints.entrySet()) {
            switchable.put(check.getKey(), new OfEndpoint(check.getKey(), check.getValue()));
        }
        return switchable;
    }

    private record OfEndpoint(String className, SecurityCheck original) implements SecurityCheck {

        @Override
        public void apply(SecurityIdentity identity, Method method, Object[] parameters) {
            SecurityCheck check = current();
            if (check != null) {
                check.apply(identity, method, parameters);
            }
        }

        @Override
        public void apply(SecurityIdentity identity, MethodDescription method, Object[] parameters) {
            SecurityCheck check = current();
            if (check != null) {
                check.apply(identity, method, parameters);
            }
        }

        @Override
        public Uni<?> nonBlockingApply(SecurityIdentity identity, Method method, Object[] parameters) {
            SecurityCheck check = current();
            return check == null ? Uni.createFrom().nullItem() : check.nonBlockingApply(identity, method, parameters);
        }

        @Override
        public Uni<?> nonBlockingApply(SecurityIdentity identity, MethodDescription method, Object[] parameters) {
            SecurityCheck check = current();
            return check == null ? Uni.createFrom().nullItem() : check.nonBlockingApply(identity, method, parameters);
        }

        @Override
        public boolean isPermitAll() {
            return original.isPermitAll();
        }

        @Override
        public boolean requiresMethodArguments() {
            return original.requiresMethodArguments();
        }

        private SecurityCheck current() {
            MutantCoverage.reachedClass(className);
            String ofTheClass = ActiveMutant.annotationRemovedFromClass(className);
            if (ActiveMutant.ANY_USER_FOR_ROLES.equals(ofTheClass)) {
                return AuthenticatedCheck.INSTANCE;
            }
            return ofTheClass != null && SwitchableSecurityCheck.SECURITY_ANNOTATIONS.contains(ofTheClass) ? null
                    : original;
        }
    }
}
