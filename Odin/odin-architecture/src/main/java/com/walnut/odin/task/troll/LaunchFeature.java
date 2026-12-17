package com.walnut.odin.task.troll;

import java.net.URI;
import java.util.function.Consumer;
import com.pinecone.hydra.task.kom.instance.InstanceEntry;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.proc.UProcess;
import com.pinecone.hydra.proc.event.ProcessEventHandler;
import com.walnut.odin.task.TaskInstantiationScenario;

public class LaunchFeature implements Pinenut {

    private boolean retry;

    private URI designatedImageURI;

    private UProcess parentProcess;

    private String processorDesignated;

    private GUID parentPid;

    private Map<String, String> startupArgs;

    private Map<String, String> contextEnvironmentVars;

    private LocalDateTime bizTimeEpoch;

    private List<ProcessEventHandler> sysProcEventHandlers;

    private boolean allowAsymmetricImage = true;

    private boolean allowInstantaneousDepartureBypass;

    private boolean businessTimeVisible = true;

    private String instanceNameQualifier;

    private transient Consumer<InstanceEntry> mInstanceWriter;
    private TaskInstantiationScenario mInstantiationScenario;
    private transient String mszExecutedProcessor;
    private transient boolean mbStartIssued;

    public String getExecutedProcessor() {
        return this.mszExecutedProcessor;
    }

    public void setExecutedProcessor( String szProcessor ) {
        this.mszExecutedProcessor = szProcessor;
    }

    public synchronized boolean claimStart() {
        if ( this.mbStartIssued ) {
            return false;
        }
        this.mbStartIssued = true;
        return true;
    }

    public TaskInstantiationScenario getInstantiationScenario() {
        if ( this.mInstantiationScenario == null ) {
            return TaskInstantiationScenario.PRODUCTION;
        }
        return this.mInstantiationScenario;
    }

    public LaunchFeature withInstantiationScenario( TaskInstantiationScenario scenario ) {
        if ( scenario == null ) {
            throw new IllegalArgumentException( "Instantiation scenario is required." );
        }
        if ( this.mInstantiationScenario != null && this.mInstantiationScenario != scenario ) {
            throw new IllegalStateException( "Conflicting instance creation scenarios." );
        }
        this.mInstantiationScenario = scenario;
        return this;
    }

    public void setInstanceWriter( Consumer<InstanceEntry> writer ) {
        this.mInstanceWriter = writer;
    }

    public Consumer<InstanceEntry> getInstanceWriter() {
        return this.mInstanceWriter;
    }

    public LaunchFeature() {
        this.bizTimeEpoch = LocalDateTime.now().minusDays( 1 ); // dtm
    }

    public boolean isRetry() {
        return this.retry;
    }

    public URI getDesignatedImageURI() {
        return this.designatedImageURI;
    }

    public UProcess getParentProcess() {
        return this.parentProcess;
    }

    public Map<String, String> getStartupArgs() {
        return this.startupArgs;
    }

    public Map<String, String> getContextEnvironmentVars() {
        return this.contextEnvironmentVars;
    }

    public GUID getParentPid() {
        return this.parentPid;
    }

    public List<ProcessEventHandler> getSysProcEventHandlers() {
        return this.sysProcEventHandlers;
    }

    public boolean isAllowAsymmetricImage() {
        return this.allowAsymmetricImage;
    }

    public void setAllowAsymmetricImage( boolean allowAsymmetricImage ) {
        this.allowAsymmetricImage = allowAsymmetricImage;
    }

    public LaunchFeature withAllowAsymmetricImage( boolean allowAsymmetricImage ) {
        this.allowAsymmetricImage = allowAsymmetricImage;
        return this;
    }

    public boolean isAllowInstantaneousDepartureBypass() {
        return this.allowInstantaneousDepartureBypass;
    }

    public void setAllowInstantaneousDepartureBypass( boolean allowInstantaneousDepartureBypass ) {
        this.allowInstantaneousDepartureBypass = allowInstantaneousDepartureBypass;
    }

    public LaunchFeature withAllowInstantaneousDepartureBypass( boolean allowInstantaneousDepartureBypass ) {
        this.allowInstantaneousDepartureBypass = allowInstantaneousDepartureBypass;
        return this;
    }

    public LaunchFeature mergeLaunchOptions( LaunchFeature that ) {
        if ( that == null ) {
            return this;
        }

        if ( that.mInstantiationScenario != null ) {
            this.withInstantiationScenario( that.mInstantiationScenario );
        }

        this.allowAsymmetricImage = that.isAllowAsymmetricImage();
        this.allowInstantaneousDepartureBypass = that.isAllowInstantaneousDepartureBypass();
        this.businessTimeVisible = that.isBusinessTimeVisible();
        this.instanceNameQualifier = that.getInstanceNameQualifier();

        if ( that.getProcessorDesignated() != null ) {
            this.processorDesignated = that.getProcessorDesignated();
        }

        if ( that.getDesignatedImageURI() != null ) {
            this.designatedImageURI = that.getDesignatedImageURI();
        }

        if ( that.getStartupArgs() != null ) {
            this.startupArgs = that.getStartupArgs();
        }

        if ( that.getContextEnvironmentVars() != null ) {
            this.contextEnvironmentVars = that.getContextEnvironmentVars();
        }

        if ( that.getParentPid() != null ) {
            this.parentPid = that.getParentPid();
        }

        if ( that.getParentProcess() != null ) {
            this.parentProcess = that.getParentProcess();
        }

        if ( that.getBizTimeEpoch() != null ) {
            this.bizTimeEpoch = that.getBizTimeEpoch();
        }

        return this;
    }

    public String getProcessorDesignated() {
        return this.processorDesignated;
    }

    public LaunchFeature withProcessorDesignated( String processorName ) {
        this.processorDesignated = this.normalizeProcessorDesignated( processorName );
        return this;
    }

    protected String normalizeProcessorDesignated( String processorName ) {
        if ( processorName == null ) {
            return null;
        }

        String szProcessorName = processorName.trim();
        if ( szProcessorName.isEmpty() || "auto".equalsIgnoreCase( szProcessorName ) ) {
            return null;
        }
        return szProcessorName;
    }

    public LaunchFeature withParentPid( GUID pid ) {
        this.parentPid = pid;
        return this;
    }

    public LocalDateTime getBizTimeEpoch() {
        return this.bizTimeEpoch;
    }

    public void setBizTimeEpoch( LocalDateTime bizTimeEpoch ) {
        this.bizTimeEpoch = bizTimeEpoch;
    }

    public boolean isBusinessTimeVisible() {
        return this.businessTimeVisible;
    }

    public void setBusinessTimeVisible( boolean businessTimeVisible ) {
        this.businessTimeVisible = businessTimeVisible;
    }

    public LaunchFeature withBusinessTimeVisible( boolean businessTimeVisible ) {
        this.businessTimeVisible = businessTimeVisible;
        return this;
    }

    public String getInstanceNameQualifier() {
        return this.instanceNameQualifier;
    }

    public void setInstanceNameQualifier( String instanceNameQualifier ) {
        this.instanceNameQualifier = instanceNameQualifier;
    }

    public LaunchFeature withInstanceNameQualifier( String instanceNameQualifier ) {
        this.instanceNameQualifier = instanceNameQualifier;
        return this;
    }

    public LaunchFeature withRetry(boolean retry ) {
        this.retry = retry;
        return this;
    }

    public LaunchFeature withDesignatedImageURI( URI designatedImageURI ) {
        this.designatedImageURI = designatedImageURI;
        return this;
    }

    public LaunchFeature withParentProcess( UProcess parent ) {
        this.parentProcess = parent;
        this.parentPid = parent.getPID();
        return this;
    }

    public LaunchFeature withStartupArgs( Map<String, String> startupArgs ) {
        this.startupArgs = startupArgs;
        return this;
    }

    public LaunchFeature withContextEnvironmentVars( Map<String, String> contextEnvironmentVars ) {
        this.contextEnvironmentVars = contextEnvironmentVars;
        return this;
    }

    public LaunchFeature withSysProcEventHandlers( List<ProcessEventHandler> sysProcEventHandlers ) {
        this.sysProcEventHandlers = sysProcEventHandlers;
        return this;
    }

    public LaunchFeature withSysProcEventHandlers( ProcessEventHandler handler ) {
        if ( this.sysProcEventHandlers == null ) {
            this.sysProcEventHandlers = new ArrayList<>();
        }
        this.sysProcEventHandlers.add( handler );
        return this;
    }

}
