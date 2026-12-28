package com.walnut.odin.conduct.schedule.entity;

import java.time.LocalDateTime;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.walnut.odin.task.troll.LaunchFeature;
import com.walnut.odin.task.TaskInstantiationScenario;

public class TaskInstantaneousContext implements Pinenut {
    /** Optional caller preparation, after round identity allocation and before publication to the scheduler. */
    private transient java.util.function.Consumer<com.pinecone.hydra.task.kom.instance.InstanceEntry> mBeforeInsert;

    public void onBeforeInsert( java.util.function.Consumer<com.pinecone.hydra.task.kom.instance.InstanceEntry> callback ) {
        this.mBeforeInsert = callback;
    }

    public java.util.function.Consumer<com.pinecone.hydra.task.kom.instance.InstanceEntry> beforeInsert() {
        return this.mBeforeInsert;
    }

    protected String mszRenderTime;

    public String getRenderTime() {
        return this.mszRenderTime;
    }

    public void setRenderTime( String value ) {
        this.mszRenderTime = value;
    }


    protected GUID                mTaskGuid;
    protected LocalDateTime       mExpectTime;
    protected LocalDateTime       mFireTime;
    protected LocalDateTime       mBusinessTimeEpoch;
    protected String              mszProcessorName;
    protected boolean             mbAllowAsymmetricImage = true;
    protected TaskInstantaneousMode mMode = TaskInstantaneousMode.Immediate;
    protected boolean             mbAllowLineageBypass;
    protected boolean             mbAllowInstantaneousDepartureBypass;


    protected String mszDebugProject;
    protected String mszDebugSource;
    protected String mszResultProvider;
    protected String mszDebugOperator;

    public void bindDebug( String szProject, String szSource, String szProvider, String szOperator ) {
        this.mszDebugProject   = szProject;
        this.mszDebugSource    = szSource;
        this.mszResultProvider = szProvider;
        this.mszDebugOperator  = szOperator;
    }

    public String getDebugProject() {
        return this.mszDebugProject;
    }

    public String getDebugSource() {
        return this.mszDebugSource;
    }

    public String getResultProvider() {
        return this.mszResultProvider;
    }

    public String getDebugOperator() {
        return this.mszDebugOperator;
    }

    public GUID getTaskGuid() {
        return this.mTaskGuid;
    }

    public void setTaskGuid( GUID taskGuid ) {
        this.mTaskGuid = taskGuid;
    }

    public LocalDateTime getExpectTime() {
        return this.mExpectTime;
    }

    public void setExpectTime( LocalDateTime expectTime ) {
        this.mExpectTime = expectTime;
    }

    public LocalDateTime getFireTime() {
        return this.mFireTime;
    }

    public void setFireTime( LocalDateTime fireTime ) {
        this.mFireTime = fireTime;
    }

    public LocalDateTime getBusinessTimeEpoch() {
        return this.mBusinessTimeEpoch;
    }

    public void setBusinessTimeEpoch( LocalDateTime businessTimeEpoch ) {
        this.mBusinessTimeEpoch = businessTimeEpoch;
    }

    public String getProcessorName() {
        return this.mszProcessorName;
    }

    public void setProcessorName( String szProcessorName ) {
        this.mszProcessorName = normalizeProcessorName( szProcessorName );
    }

    public boolean isAllowAsymmetricImage() {
        return this.mbAllowAsymmetricImage;
    }

    public void setAllowAsymmetricImage( boolean allowAsymmetricImage ) {
        this.mbAllowAsymmetricImage = allowAsymmetricImage;
    }

    public TaskInstantaneousMode getMode() {
        return this.mMode;
    }

    public void setMode( TaskInstantaneousMode mode ) {
        this.mMode = mode;
    }

    public boolean isAllowLineageBypass() {
        return this.mbAllowLineageBypass;
    }

    public void setAllowLineageBypass( boolean allowLineageBypass ) {
        this.mbAllowLineageBypass = allowLineageBypass;
    }

    public boolean isAllowInstantaneousDepartureBypass() {
        return this.mbAllowInstantaneousDepartureBypass;
    }

    public void setAllowInstantaneousDepartureBypass( boolean allowInstantaneousDepartureBypass ) {
        this.mbAllowInstantaneousDepartureBypass = allowInstantaneousDepartureBypass;
    }

    public LaunchFeature toLaunchFeature() {
        LaunchFeature launchFeature = new LaunchFeature();
        launchFeature.withInstantiationScenario( this.getInstantiationScenario() );
        launchFeature.withAllowAsymmetricImage( this.mbAllowAsymmetricImage );
        launchFeature.withAllowInstantaneousDepartureBypass( this.mbAllowInstantaneousDepartureBypass );

        if ( this.mszProcessorName != null && !this.mszProcessorName.isEmpty() ) {
            launchFeature.withProcessorDesignated( this.mszProcessorName );
        }

        if ( this.mBusinessTimeEpoch != null ) {
            launchFeature.setBizTimeEpoch( this.mBusinessTimeEpoch );
        }

        return launchFeature;
    }

    public TaskInstantiationScenario getInstantiationScenario() {
        if ( this.mMode == TaskInstantaneousMode.Debug ) {
            return TaskInstantiationScenario.DEBUG;
        }
        return TaskInstantiationScenario.PRODUCTION;
    }

    protected static String normalizeProcessorName( String processorName ) {
        if ( processorName == null ) {
            return null;
        }

        String szProcessorName = processorName.trim();
        if ( szProcessorName.isEmpty() || "auto".equalsIgnoreCase( szProcessorName ) ) {
            return null;
        }
        return szProcessorName;
    }

}
