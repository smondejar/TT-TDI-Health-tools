package uk.ttdiag;

import java.util.Arrays;

/** The latest value of everything read, at one moment. NaN means not measured. */
public final class Sample {
    public enum S {
        RPM, MAF_GS, MAP_KPA, PEDAL_PCT, EGR_A_ASK, EGR_A_ACT, EGR_B_ASK, EGR_B_ACT,
        SOOT_CALC_G, SOOT_MEAS_G, ASH_G, REGEN_DIST_KM, REGEN_TIME_MIN, DPF_IN_C, DPF_OUT_C,
        COOLANT_C, INTAKE_C, BARO_KPA, EGT1_C, EGT2_C, EGT3_C, EGT4_C, REGEN_BYTE, CODES_DIST_KM, BATTERY_V,
        // Unidentified addresses, recorded raw so that drives can show what they are:
        // P_ = possibly filter differential pressure, V_ = possibly that sensor's
        // voltage, T_ = possibly oil temperature.
        P_10E2, P_116F, P_14F5, P_162F, V_103C, V_158F, T_1064, T_11D0, T_11E9, T_1644,
        // for the intake: engine load, road speed, exhaust oxygen, coolant and
        // charge cooler temperature sensors
        LOAD_PCT, SPEED_KMH, LAMBDA, O2_MA, ECT1_C, ECT2_C, CACT1_C, CACT2_C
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

    /** Pressure in the intake, kPa: the engine computer's own hPa reading (it goes past 255), else PID 0B. */
    public double intakeKpa() {
        double hpa = get(S.V_103C);
        return Double.isNaN(hpa) ? get(S.MAP_KPA) : hpa / 10;
    }

    public void set(S name, double value) {
        values[name.ordinal()] = value;
    }
}
