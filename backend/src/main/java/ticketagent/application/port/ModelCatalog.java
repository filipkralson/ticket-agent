package ticketagent.application.port;

import java.util.List;

/** The models offered by the gateway. */
public interface ModelCatalog {

    class GatewayDownException extends RuntimeException {
        public GatewayDownException(Throwable cause) {
            super(cause);
        }
    }

    List<String> chatModels() throws GatewayDownException;
}
