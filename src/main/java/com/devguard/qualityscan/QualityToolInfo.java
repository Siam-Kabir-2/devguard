package com.devguard.qualityscan;

/** Scanner metadata stored with the evidence so a report shows which tool and rules produced it. */
public record QualityToolInfo(String name, String version, String ruleset) {
}
