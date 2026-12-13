package com.termux.app;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;

/**
 * Arranca el servidor de Termux:X11 (CmdEntryPoint) desde la terminal con app_process
 * y guarda en ~/x11-error.txt cualquier excepcion que Android esconderia (logcat esta bloqueado).
 */
public class X11Boot {
    private static void guardar(Throwable t, String quien) {
        try {
            String home = System.getenv("HOME");
            if (home == null) home = "/data/data/com.termux/files/home";
            PrintWriter w = new PrintWriter(new FileWriter(new File(home, "x11-error.txt"), true));
            w.println("== " + quien + " " + new java.util.Date());
            t.printStackTrace(w);
            w.println();
            w.close();
        } catch (Throwable ignore) {
        }
    }

    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                guardar(e, "hilo " + t.getName());
                System.err.println("X11Boot: error en " + t.getName() + ": " + e);
                System.exit(3);
            }
        });
        String lib = System.getenv("X11_LIB");
        if (lib != null && lib.length() > 0) {
            try {
                System.load(lib);
            } catch (Throwable e) {
                guardar(e, "cargar " + lib);
                System.err.println("X11Boot: no pude cargar " + lib + ": " + e);
                System.exit(4);
            }
        }
        try {
            com.termux.x11.CmdEntryPoint.main(args);
        } catch (Throwable e) {
            guardar(e, "main");
            System.err.println("X11Boot: " + e);
            System.exit(2);
        }
    }
}
