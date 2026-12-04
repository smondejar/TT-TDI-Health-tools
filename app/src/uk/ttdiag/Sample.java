package uk.ttdiag;

import java.util.Arrays;

/** The latest value of everything read, at one moment. NaN means not measured. */
public final class Sample {
    public enum S {
        RPM, MAF_GS, MAP_KPA, PEDAL_PCT, EGR_A_ASK, EGR_A_ACT, EGR_B_ASK, EGR_B_ACT,
        SOOT_CALC_G, SOOT_MEAS_G, ASH_G, REGEN_DIST_KM, REGEN_TIME_MIN, DPF_IN_C, DPF_OUT_C,
        COOLANT_C, INTAKE_C, BARO_KPA, EGT1_C, EGT2_C, EGT3_C, EGT4_C, REGEN_BYTE, CODES_DIST_KM, BATTERY_V,
        // Unidentified addresses, recorded raw so that drives can show what they are:
        // P_ = possibly filter differential pressure, T_ = possibly oil temperature.
        P_10E2, P_1104, P_116F, P_1438, P_14F5, P_162F, T_1169, T_116A, T_18A4
    }

    public final long timeMs;
    private final double[] values = new double[S.values().length];

    public Sample(long timeMs) {
        this.timeMs = timeMs;
        Arrays.fill(values, Double.NaN);
    }

    /** The same values at a later time, to be updated by the next replies. */
    public Sample next(long laterMs) {
        Sample s = new Sample(laterMs);
        System.arraycopy(values, 0, s.values, 0, values.length);
        return s;
    }

    public double get(S name) {
        return values[name.ordinal()];
    }

    public void set(S name, double value) {
        values[name.ordinal()] = value;
    }
}
