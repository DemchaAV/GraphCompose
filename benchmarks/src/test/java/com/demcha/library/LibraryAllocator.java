package com.demcha.library;

/** Stands for a library outside {@code com.demcha.compose} that allocates when it is called. */
public final class LibraryAllocator {

    private LibraryAllocator() {
    }

    public static double[] make(int length) {
        return new double[length];
    }
}
