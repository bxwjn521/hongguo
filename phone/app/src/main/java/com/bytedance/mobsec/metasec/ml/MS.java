package com.bytedance.mobsec.metasec.ml;

import c71.a;

/** Minimal Java bridge class for libmetasec_ml.so callbacks and signatures. */
public class MS extends a {
    public static volatile long y5Handle;
    public static volatile long l2Handle;
    public static volatile String msDataPath = "/data/local/tmp/.msdata";

    public MS() {}

    public static Object b(int id, int p1, long p2, String p3, Object p4) {
        switch (id) {
            case 0x10003:
                return msDataPath;
            case 0x1000010:
                return Integer.valueOf(75132);
            case 0x1000011:
                return "7.5.1.32";
            case 0x1000000e:
                return Long.valueOf(System.currentTimeMillis());
            case 0x2000001:
                if (p2 != 0L) y5Handle = p2;
                return Boolean.TRUE;
            case 0x2000002:
                if (p2 != 0L) l2Handle = p2;
                return Boolean.TRUE;
            default:
                return null;
        }
    }
}
