package io.github.danielemasone.archrules.fixtures.origin;

import io.github.danielemasone.archrules.fixtures.bridge.Bridge;
import io.github.danielemasone.archrules.fixtures.target.BoundaryTarget;

public final class DependencyOrigin {
    BoundaryTarget field;

    public static final class Signature {
        public Signature(BoundaryTarget target) {
        }
    }

    public static final class Call {
        void invoke() {
            BoundaryTarget.touch();
        }
    }

    public static final class Inheritance extends BoundaryTarget {
    }

    public static final class Implementation implements BoundaryTarget.Contract {
    }

    @BoundaryTarget.Marker
    public static final class Annotation {
    }

    public static final class ThroughBridge {
        Bridge bridge;
    }

    public static final class SamePackage {
        AllowedOrigin origin;
    }
}
