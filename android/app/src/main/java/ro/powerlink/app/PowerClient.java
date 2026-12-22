package ro.powerlink.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import javax.net.ssl.HttpsURLConnection;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class PowerClient {
    enum Action {
        STATUS("status", "GET", 200, "PowerLink/1 ready"),
        SHUTDOWN("shutdown", "POST", 202, "PowerLink/1 accepted"),
        RESTART("restart", "POST", 202, "PowerLink/1 accepted"),
        SLEEP("sleep", "POST", 202, "PowerLink/1 accepted");

        final String path;
        final String method;
        final int code;
        final String response;

        Action(String path, String method, int code, String response) {
            this.path = path;
            this.method = method;
            this.code = code;
            this.response = response;
        }
    }

    static String normalizeAddress(String input) throws Exception {
        URI uri = new URI(input);
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
            || !host.toLowerCase(Locale.ROOT).endsWith(".ts.net") || uri.getPort() != 8443
            || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
            || (uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath()))) {
            throw new IllegalArgumentException("Enter the HTTPS address shown by PowerLink on Windows.");
        }
        return "https://" + host.toLowerCase(Locale.ROOT) + ":8443";
    }

    static void validateToken(String token) {
        if (token == null || !token.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("The pairing code must contain 64 characters.");
        }
    }

    static void request(Context context, String input, String secret, Action action) throws Exception {
        String host = normalizeAddress(input);
        validateToken(secret);
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network network = manager.getActiveNetwork();
        NetworkCapabilities capabilities = network != null ? manager.getNetworkCapabilities(network) : null;
        // Avoid routing a credential to an unrelated network when Tailscale is off.
        if (capabilities == null || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            throw new IllegalStateException("Connect Tailscale on your phone.");
        }
        URL url = new URL(host + "/v1/" + action.path);
        HttpsURLConnection connection = (HttpsURLConnection) network.openConnection(url);
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);
            connection.setRequestMethod(action.method);
            connection.setRequestProperty("Authorization", "Bearer " + secret);
            connection.setRequestProperty("Accept", "text/plain");
            if ("POST".equals(action.method)) {
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(0);
                connection.getOutputStream().close();
            }
            int code = connection.getResponseCode();
            if (code == 401 || code == 403) {
                throw new IllegalStateException("The Tailscale account or pairing code is not authorized.");
            }
            if (code != action.code) {
                throw new IllegalStateException("The PC did not accept the request (HTTP " + code + ").");
            }
            try (InputStream inputStream = connection.getInputStream()) {
                byte[] buffer = new byte[128];
                ByteArrayOutputStream response = new ByteArrayOutputStream();
                int count;
                while ((count = inputStream.read(buffer)) != -1) {
                    if (response.size() + count > 128) {
                        throw new IllegalStateException("Unexpected server response.");
                    }
                    response.write(buffer, 0, count);
                }
                if (!action.response.equals(new String(response.toByteArray(), StandardCharsets.UTF_8))) {
                    throw new IllegalStateException("Unexpected PowerLink response.");
                }
            }
        } finally {
            connection.disconnect();
        }
    }
}
