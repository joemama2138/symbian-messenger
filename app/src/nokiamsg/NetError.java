package nokiamsg;

import java.io.IOException;

/** An error the gateway reported, or a reply that did not come from it. */
final class NetError extends IOException {
    final String code;

    NetError(String code, String text) {
        super(text);
        this.code = code;
    }
}
