package dev.howard.colorosenhance.updates;

import android.content.Context;
import dev.howard.colorosenhance.R;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;

/** One launch/manual check; no token, settings upload, periodic work, or download/installation backend. */
public final class GitHubUpdateClient {
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;
    interface Connections { HttpsURLConnection open(String url) throws IOException; }
    private interface ReleaseParser { ReleaseInfo parse(String body) throws JSONException; }
    public record Result(ReleaseInfo release, String error) {
        public boolean successful() { return release != null; }
    }
    private final Connections connections;
    public GitHubUpdateClient() {
        this(url -> (HttpsURLConnection) URI.create(url).toURL().openConnection());
    }
    GitHubUpdateClient(Connections connections) { this.connections = connections; }

    public Result check(boolean includePrereleases) {
        return check(includePrereleases, null);
    }

    public Result check(boolean includePrereleases, Context context) {
        if (includePrereleases) {
            Result listed = fetch(ReleaseInfo.SOURCE_RELEASES_API_URL + "?per_page=10", ReleaseInfo::latestListed, context);
            if (listed.release() != null || listed.error() != null) return listed;
        }
        return fetch(ReleaseInfo.API_URL, ReleaseInfo::parse, context);
    }

    private Result fetch(String url, ReleaseParser parser, Context context) {
        HttpsURLConnection connection = null;
        try {
            connection = connections.open(url);
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(10000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/vnd.github.full+json");
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            connection.setRequestProperty("User-Agent", "ColorOS-Enhance-UpdateCheck");
            int status = connection.getResponseCode();
            if (status == 404) return failed(context, R.string.update_release_not_found, "暂未找到可用的正式版本，请稍后重试或查看发布页。");
            if (status == 429 || (status == 403 && ("0".equals(connection.getHeaderField("X-RateLimit-Remaining"))
                    || connection.getHeaderField("Retry-After") != null)))
                return failed(context, R.string.update_rate_limited, "GitHub 请求过于频繁，请稍后重试或查看发布页。");
            if (status != 200) return failed(context, R.string.update_http_error, "GitHub 暂时无法访问（HTTP " + status + "），请稍后重试。", status);
            if (connection.getContentLengthLong() > MAX_RESPONSE_BYTES) return invalid(context);
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) return failed(context, R.string.update_cancelled, "检查已取消。");
                    if (count > MAX_RESPONSE_BYTES - bytes.size()) return invalid(context);
                    bytes.write(buffer, 0, count);
                }
                return new Result(parser.parse(bytes.toString(StandardCharsets.UTF_8)), null);
            }
        } catch (SocketTimeoutException timeout) {
            return failed(context, R.string.update_timeout, "连接 GitHub 超时，请检查网络后重试。");
        } catch (JSONException | IllegalArgumentException invalid) {
            return invalid(context);
        } catch (IOException | SecurityException unavailable) {
            return failed(context, R.string.update_connection_error, "无法连接 GitHub，请检查网络后重试，或在浏览器中查看发布页。");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
    private static Result failed(Context context, int resource, String fallback, Object... args) {
        return new Result(null, context == null ? fallback : context.getString(resource, args));
    }

    private static Result invalid(Context context) {
        return failed(context, R.string.update_invalid_release, "发布信息不完整或格式不匹配，请在发布页核对版本。");
    }
}
