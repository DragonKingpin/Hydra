package com.walnut.odin.conduct.schedule.launch;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.task.kom.instance.InstanceEntry;
import com.walnut.odin.conduct.schedule.entity.TaskInstantaneousContext;
import com.walnut.odin.conduct.schedule.entity.TaskInstantaneousMode;
import com.walnut.odin.task.TaskInstantiationScenario;
import com.walnut.odin.task.launch.LaunchProvideTaskParam;
import com.walnut.odin.task.launch.TaskLaunchFeatureProvider;
import com.walnut.odin.task.launch.TaskLaunchFeatureProviderRegistry;
import com.walnut.odin.task.troll.LaunchFeature;

class TaskInstantiationScenarioTest {

    @Test
    void temporaryInstantiationDoesNotImplyDebug() {
        TaskInstantaneousContext context = new TaskInstantaneousContext();
        context.setMode( TaskInstantaneousMode.Temporary );
        Assertions.assertEquals( TaskInstantiationScenario.PRODUCTION, context.toLaunchFeature().getInstantiationScenario() );
        context.setMode( TaskInstantaneousMode.Debug );
        Assertions.assertEquals( TaskInstantiationScenario.DEBUG, context.toLaunchFeature().getInstantiationScenario() );
        context.setMode( TaskInstantaneousMode.Immediate );
        Assertions.assertEquals( TaskInstantiationScenario.PRODUCTION, context.toLaunchFeature().getInstantiationScenario() );
    }

    @Test
    void batchResolutionRestoresDebugIdentityAndSnapshotAfterRestart() {
        InstanceEntry debug = this.instance( "debug-instance" );
        InstanceEntry production = this.instance( "production-instance" );
        StubResolver resolver = new StubResolver();
        resolver.mRecords = List.of( Map.of(
                "instanceGuid", "debug-instance", "sourceRef", "original-revision", "resultProvider", "SERPENT"
        ) );

        Map<GUID, LaunchProvideTaskParam> params = resolver.resolve( List.of( debug, production ) );
        Assertions.assertEquals( 1, resolver.mnQueries );
        Assertions.assertEquals( 2, resolver.mnQuerySize );
        Assertions.assertEquals( TaskInstantiationScenario.DEBUG, params.get( debug.getGuid() ).getInstantiationScenario() );
        Assertions.assertEquals( "original-revision", params.get( debug.getGuid() ).getDebugSource() );
        Assertions.assertEquals( "SERPENT", params.get( debug.getGuid() ).getResultProvider() );
        Assertions.assertEquals( TaskInstantiationScenario.PRODUCTION, params.get( production.getGuid() ).getInstantiationScenario() );

        InstanceEntry retry = this.instance( "debug-instance" );
        Mockito.when( retry.getRetryCnt() ).thenReturn( 1 );
        LaunchProvideTaskParam restored = resolver.resolve( List.of( retry ) ).get( retry.getGuid() );
        Assertions.assertEquals( TaskInstantiationScenario.DEBUG, restored.getInstantiationScenario() );
        Assertions.assertEquals( "original-revision", restored.getDebugSource() );
        Assertions.assertEquals( 1, restored.getRetryCnt() );
    }

    @Test
    void identityReadFailureCannotFallBackToProduction() {
        StubResolver resolver = new StubResolver();
        resolver.mbFail = true;
        Assertions.assertThrows( IllegalStateException.class, () -> resolver.resolve( List.of( this.instance( "debug-instance" ) ) ) );
    }

    @Test
    void providerReplacementAndLaterOptionsKeepAuthoritativeScenario() {
        LaunchProvideTaskParam param = new LaunchProvideTaskParam();
        param.setInstantiationScenario( TaskInstantiationScenario.DEBUG );
        TaskLaunchFeatureProviderRegistry registry = new TaskLaunchFeatureProviderRegistry();
        registry.addProvider( new TaskLaunchFeatureProvider() {
            @Override
            public boolean supports( LaunchProvideTaskParam input ) {
                return true;
            }

            @Override
            public LaunchFeature apply( LaunchProvideTaskParam input, LaunchFeature feature ) {
                Assertions.assertEquals( TaskInstantiationScenario.DEBUG, input.getInstantiationScenario() );
                Assertions.assertEquals( TaskInstantiationScenario.DEBUG, feature.getInstantiationScenario() );
                return new LaunchFeature().withStartupArgs( Map.of( "revision", "pinned" ) );
            }
        } );
        LaunchFeature feature = registry.apply( param, new LaunchFeature() );
        feature.mergeLaunchOptions( new LaunchFeature() );
        Assertions.assertEquals( TaskInstantiationScenario.DEBUG, feature.getInstantiationScenario() );
        Assertions.assertEquals( "pinned", feature.getStartupArgs().get( "revision" ) );
        Assertions.assertThrows( IllegalStateException.class, () -> feature.mergeLaunchOptions(
                new LaunchFeature().withInstantiationScenario( TaskInstantiationScenario.PRODUCTION )
        ) );
    }

    protected InstanceEntry instance( String szGuid ) {
        GUID guid = Mockito.mock( GUID.class );
        Mockito.when( guid.toString() ).thenReturn( szGuid );
        InstanceEntry instance = Mockito.mock( InstanceEntry.class );
        Mockito.when( instance.getGuid() ).thenReturn( guid );
        return instance;
    }

    protected static class StubResolver extends RavenTaskLaunchParamResolver {

        protected List<Map<String, Object>> mRecords = List.of();
        protected int                      mnQueries;
        protected int                      mnQuerySize;
        protected boolean                  mbFail;

        protected StubResolver() {
            super( null );
        }

        @Override
        protected List<Map<String, Object>> findDebugContexts( Collection<GUID> instanceGuids ) {
            this.mnQueries++;
            this.mnQuerySize = instanceGuids.size();
            if ( this.mbFail ) {
                throw new IllegalStateException( "Identity storage unavailable." );
            }
            return this.mRecords;
        }
    }
}
