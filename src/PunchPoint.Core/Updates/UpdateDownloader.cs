using System.Net.Http;
using System.Security.Cryptography;

namespace PunchPoint.Core.Updates;

public sealed record UpdateDownloadResult(bool Ok, string Path, string Message);

/// <summary>
/// Downloads the Windows installer attached to a release into a temporary folder and checks it
/// against the release's own size and SHA-256 before anything is run.
/// </summary>
public static class UpdateDownloader
{
    public static async Task<UpdateDownloadResult> DownloadAsync(UpdateInfo update, IProgress<int>? progress,
        CancellationToken token = default)
    {
        var asset = update.Installer;
        if (asset is null)
            return new UpdateDownloadResult(false, "", "This release has no Windows installer attached.");

        string folder = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "PunchPointUpdate");
        string target = System.IO.Path.Combine(folder, asset.Name);

        try
        {
            Directory.CreateDirectory(folder);

            using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(30) };
            http.DefaultRequestHeaders.UserAgent.ParseAdd("PunchPoint-Update");

            using var response = await http.GetAsync(asset.Url, HttpCompletionOption.ResponseHeadersRead, token);
            if (!response.IsSuccessStatusCode)
                return new UpdateDownloadResult(false, "", $"The download failed (HTTP {(int)response.StatusCode}).");

            long total = response.Content.Headers.ContentLength ?? asset.Size;

            await using (var file = File.Create(target))
            await using (var stream = await response.Content.ReadAsStreamAsync(token))
            {
                var buffer = new byte[81920];
                long done = 0;
                int read;
                while ((read = await stream.ReadAsync(buffer.AsMemory(), token)) > 0)
                {
                    await file.WriteAsync(buffer.AsMemory(0, read), token);
                    done += read;
                    if (total > 0) progress?.Report((int)Math.Min(100, done * 100 / total));
                }
            }

            if (asset.Size > 0 && new FileInfo(target).Length != asset.Size)
            {
                TryDelete(target);
                return new UpdateDownloadResult(false, "", "The download came through incomplete. Try again.");
            }

            if (!string.IsNullOrWhiteSpace(asset.Digest) && !MatchesDigest(target, asset.Digest))
            {
                TryDelete(target);
                return new UpdateDownloadResult(false, "", "The downloaded file does not match the release. Nothing was installed.");
            }

            progress?.Report(100);
            return new UpdateDownloadResult(true, target, "Downloaded.");
        }
        catch (OperationCanceledException)
        {
            TryDelete(target);
            return new UpdateDownloadResult(false, "", "The download was cancelled.");
        }
        catch (Exception ex)
        {
            TryDelete(target);
            return new UpdateDownloadResult(false, "", "The download failed: " + ex.Message);
        }
    }

    /// <summary>Accepts GitHub's "sha256:&lt;hex&gt;" form (other algorithms are not checked).</summary>
    public static bool MatchesDigest(string file, string digest)
    {
        const string prefix = "sha256:";
        if (!digest.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)) return true;

        string expected = digest[prefix.Length..].Trim();
        string actual = Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(file)));
        return string.Equals(expected, actual, StringComparison.OrdinalIgnoreCase);
    }

    private static void TryDelete(string file)
    {
        try { if (File.Exists(file)) File.Delete(file); } catch { }
    }
}
