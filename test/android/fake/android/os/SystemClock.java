package android.os; public class SystemClock { public static long elapsedRealtime(){return 1000000+System.nanoTime()/1000000;} }
