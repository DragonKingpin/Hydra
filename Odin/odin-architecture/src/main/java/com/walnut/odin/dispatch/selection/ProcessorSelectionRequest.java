package com.walnut.odin.dispatch.selection;

public class ProcessorSelectionRequest {

    private String execArch;
    private String designatedProcessor;
    private String affinityProcessor;

    public String getExecArch() {
        return this.execArch;
    }

    public void setExecArch( String execArch ) {
        this.execArch = execArch;
    }

    public String getDesignatedProcessor() {
        return this.designatedProcessor;
    }

    public void setDesignatedProcessor( String designatedProcessor ) {
        this.designatedProcessor = designatedProcessor;
    }

    public String getAffinityProcessor() {
        return this.affinityProcessor;
    }

    public void setAffinityProcessor( String affinityProcessor ) {
        this.affinityProcessor = affinityProcessor;
    }
}
