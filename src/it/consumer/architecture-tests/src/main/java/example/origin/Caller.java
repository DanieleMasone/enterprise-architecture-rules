package example.origin;

import example.target.Gateway;

public final class Caller {
    public int currentValue() {
        return Gateway.value();
    }
}
