package com.walnut.odin.task.troll;

import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.walnut.odin.task.TaskInstantiationScenario;

class TaskInstantiationEnvironmentTest {

    @Test
    void finalEnvironmentPreservesBusinessValuesAndAddsTypedScenario() {
        TrollTaskExecutionLauncher launcher = Mockito.mock( TrollTaskExecutionLauncher.class, Mockito.CALLS_REAL_METHODS );
        Map<String, String> supplied = Map.of( "BUSINESS_SETTING", "preserved" );
        LaunchFeature feature = new LaunchFeature().withInstantiationScenario( TaskInstantiationScenario.DEBUG )
                .withContextEnvironmentVars( supplied );
        Map<String, String> environment = launcher.executionEnvironment( feature );
        Assertions.assertEquals( "DEBUG", environment.get( TaskInstantiationScenario.ENVIRONMENT_KEY ) );
        Assertions.assertEquals( "preserved", environment.get( "BUSINESS_SETTING" ) );
        Assertions.assertFalse( supplied.containsKey( TaskInstantiationScenario.ENVIRONMENT_KEY ) );
        Assertions.assertEquals( "PRODUCTION", launcher.executionEnvironment( new LaunchFeature() )
                .get( TaskInstantiationScenario.ENVIRONMENT_KEY ) );
    }

    @Test
    void engineCannotOverrideKernelScenario() {
        TrollTaskExecutionLauncher launcher = Mockito.mock( TrollTaskExecutionLauncher.class, Mockito.CALLS_REAL_METHODS );
        LaunchFeature feature = new LaunchFeature().withInstantiationScenario( TaskInstantiationScenario.DEBUG )
                .withContextEnvironmentVars( Map.of( TaskInstantiationScenario.ENVIRONMENT_KEY, "PRODUCTION" ) );
        Assertions.assertThrows( IllegalStateException.class, () -> launcher.executionEnvironment( feature ) );
    }
}
