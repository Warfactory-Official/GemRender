package com.wf.gemrender.direct;

import org.joml.Vector3f;

/**
 * Iron-sight legibility for the next {@link DirectPass#HAND} flush; consumed by it. Positions in the submitted pose's
 * output space (metres for a pose that scales to metres). {@code weight == 0} => off.
 * Front: unlit within {@code frontRadius}, + {@code frontLift}. Rear: darkened to {@code rearKeep} behind {@code rearReach}
 * along rear -> front, within {@code rearRadius} of that line. Iris guest path: not applied.
 */
public final class SightFocus {
    private static final Vector3f FRONT = new Vector3f();
    private static final Vector3f REAR = new Vector3f();
    private static float weight, frontRadius, frontLift, rearKeep, rearReach, rearRadius;

    private SightFocus() {
    }

    public static void set(Vector3f front, Vector3f rear, float weight, float frontRadius, float frontLift,
                           float rearKeep, float rearReach, float rearRadius) {
        FRONT.set(front);
        REAR.set(rear);
        SightFocus.weight = weight;
        SightFocus.frontRadius = frontRadius;
        SightFocus.frontLift = frontLift;
        SightFocus.rearKeep = rearKeep;
        SightFocus.rearReach = rearReach;
        SightFocus.rearRadius = rearRadius;
    }

    static boolean active() {
        return weight > 0;
    }

    static void apply(DirectProgram program, boolean hand) {
        if (hand && weight > 0 && FRONT.distanceSquared(REAR) > 1e-10f) {
            program.sightFocus(FRONT, REAR, weight, frontRadius, frontLift, rearKeep, rearReach, rearRadius);
        } else {
            program.sightFocusOff();
        }
        if (hand) {
            weight = 0;
        }
    }
}
