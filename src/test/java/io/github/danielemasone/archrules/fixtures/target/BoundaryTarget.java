package io.github.danielemasone.archrules.fixtures.target;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public class BoundaryTarget {

    public static void touch() {
    }

    public interface Contract {
    }

    @Retention(RetentionPolicy.CLASS)
    public @interface Marker {
    }
}
