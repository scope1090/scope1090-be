package org.teamerum.common;

/** 단위 변환 (SPEC 5.2) */
public final class Units {
    private Units() {}

    public static final double FEET_PER_METER = 3.28084;
    public static final double KNOTS_PER_MPS = 1.943844;
    public static final double FPM_PER_MPS = 196.850394;
    public static final double KM_PER_NM = 1.852;

    public static int metersToFeet(double meters) {
        return (int) Math.round(meters * FEET_PER_METER);
    }

    public static double mpsToKnots(double mps) {
        return mps * KNOTS_PER_MPS;
    }

    public static int mpsToFpm(double mps) {
        return (int) Math.round(mps * FPM_PER_MPS);
    }

    public static double kmToNm(double km) {
        return km / KM_PER_NM;
    }
}
