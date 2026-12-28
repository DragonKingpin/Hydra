package com.walnut.redstone.ether.shuttle.client.object;

/** Only explicit Red operations require the extension; ordinary S3 requests omit it. */
public enum RedDeleteOptions {
    KEEP, PRUNE_EMPTY, S3_DEFAULT
}
