// Hemman vuokratuolilaskuri for Windows: one window (WebView2) with the calculator page,
// and a small native bridge for sending mail over SMTP, storing the mail password with
// Windows DPAPI, and saving files. No personal data lives in this code: settings are read
// from %APPDATA%\HemmaLaskuri\asetukset.json (or hemma-asetukset.json next to the exe on first run).
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Mail;
using System.Reflection;
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using System.Xml;

namespace HemmaLaskuri
{
    static class Program
    {
        public static readonly string DataDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "HemmaLaskuri");
        public static readonly string LocalDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "HemmaLaskuri");

        [STAThread]
        static void Main()
        {
            Directory.CreateDirectory(DataDir);
            Directory.CreateDirectory(LocalDir);
            AppDomain.CurrentDomain.AssemblyResolve += (s, e) =>
            {
                string name = new AssemblyName(e.Name).Name + ".dll";
                var bytes = Resource(name);
                return bytes == null ? null : Assembly.Load(bytes);
            };
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Run();
        }

        [MethodImpl(MethodImplOptions.NoInlining)]
        static void Run() { Application.Run(new MainForm()); }

        public static byte[] Resource(string name)
        {
            var asm = Assembly.GetExecutingAssembly();
            string res = asm.GetManifestResourceNames().FirstOrDefault(n => n.EndsWith(name, StringComparison.OrdinalIgnoreCase));
            if (res == null) return null;
            using (var s = asm.GetManifestResourceStream(res)) using (var m = new MemoryStream()) { s.CopyTo(m); return m.ToArray(); }
        }

        /// Writes an embedded file to disk if it is missing or different.
        public static string Extract(string name, string dir)
        {
            Directory.CreateDirectory(dir);
            string path = Path.Combine(dir, name);
            var bytes = Resource(name);
            if (!File.Exists(path) || new FileInfo(path).Length != bytes.Length || !File.ReadAllBytes(path).SequenceEqual(bytes))
                File.WriteAllBytes(path, bytes);
            return path;
        }
    }

    public class MainForm : Form
    {
        Microsoft.Web.WebView2.WinForms.WebView2 web;
        public Bridge Bridge;

        public MainForm()
        {
            Text = "Hemman vuokratuolilaskuri";
            try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { }
            var wa = Screen.PrimaryScreen.WorkingArea;
            Size = new Size(Math.Min(1100, wa.Width - 40), Math.Min(950, wa.Height - 40));
            StartPosition = FormStartPosition.CenterScreen;
            BackColor = Color.FromArgb(0xF6, 0xF3, 0xEE);
            web = new Microsoft.Web.WebView2.WinForms.WebView2 { Dock = DockStyle.Fill };
            Controls.Add(web);
            Bridge = new Bridge(this);
            Load += async (s, e) => await Init();
        }

        async System.Threading.Tasks.Task Init()
        {
            try
            {
                string bin = Path.Combine(Program.LocalDir, "bin");
                Program.Extract("WebView2Loader.dll", bin);
                Microsoft.Web.WebView2.Core.CoreWebView2Environment.SetLoaderDllFolderPath(bin);
                string www = Path.Combine(Program.LocalDir, "www");
                Program.Extract("index.html", www);
                var env = await Microsoft.Web.WebView2.Core.CoreWebView2Environment.CreateAsync(null, Path.Combine(Program.LocalDir, "WebView2"));
                await web.EnsureCoreWebView2Async(env);
                var core = web.CoreWebView2;
                core.Settings.AreDevToolsEnabled = false;
                core.Settings.IsStatusBarEnabled = false;
                core.Settings.AreDefaultContextMenusEnabled = true;
                core.SetVirtualHostNameToFolderMapping("hemma.local", www, Microsoft.Web.WebView2.Core.CoreWebView2HostResourceAccessKind.Deny);
                core.AddHostObjectToScript("Hemma", Bridge);
                await core.AddScriptToExecuteOnDocumentCreatedAsync("window.Android = chrome.webview.hostObjects.sync.Hemma; window.HEMMA_DESKTOP = true;");
                core.NewWindowRequested += (s, e) => { e.Handled = true; OpenExternal(e.Uri); };
                core.Navigate("https://hemma.local/index.html");
            }
            catch (Exception ex)
            {
                MessageBox.Show(this,
                    "Sovellus ei käynnistynyt: " + ex.Message + "\n\nTarvitaan Microsoft Edge WebView2 -ajonaikainen osa (on valmiina Windows 10/11:ssä). " +
                    "Sen voi asentaa osoitteesta https://go.microsoft.com/fwlink/p/?LinkId=2124703",
                    Text, MessageBoxButtons.OK, MessageBoxIcon.Error);
                Close();
            }
        }

        static void OpenExternal(string uri)
        {
            if (uri != null && (uri.StartsWith("https://") || uri.StartsWith("mailto:")))
                try { Process.Start(new ProcessStartInfo(uri) { UseShellExecute = true }); } catch { }
        }

        TimmaForm timma;
        static string TimmaFlag => Path.Combine(Program.LocalDir, "timma-ulos");

        public void OpenTimma(string url)
        {
            if (timma != null && !timma.IsDisposed) { if (timma.WindowState == FormWindowState.Minimized) timma.WindowState = FormWindowState.Normal; timma.Activate(); return; }
            timma = new TimmaForm(this, url, File.Exists(TimmaFlag));
            try { File.Delete(TimmaFlag); } catch { }
            timma.Show();
        }

        public void TimmaLogout()
        {
            if (timma != null && !timma.IsDisposed) timma.Logout();
            else try { File.WriteAllText(TimmaFlag, "1"); } catch { }
        }

        public void Js(string code)
        {
            if (IsDisposed) return;
            BeginInvoke((Action)(() => { try { web.CoreWebView2?.ExecuteScriptAsync(code); } catch { } }));
        }
    }

    /// Timma web in its own window and its own browser data (cookies), so logging out can wipe it.
    /// The user logs in himself; every PDF he opens or downloads there is handed to the calculator.
    public class TimmaForm : Form
    {
        readonly Microsoft.Web.WebView2.WinForms.WebView2 web;
        readonly MainForm main;
        readonly string start;
        readonly bool wipe;
        readonly HashSet<string> seen = new HashSet<string>();
        int added;
        static readonly JavaScriptSerializer Json = new JavaScriptSerializer { MaxJsonLength = int.MaxValue };

        public TimmaForm(MainForm m, string url, bool wipeFirst)
        {
            main = m; start = url; wipe = wipeFirst;
            Text = "Timma";
            try { Icon = m.Icon; } catch { }
            var wa = Screen.PrimaryScreen.WorkingArea;
            Size = new Size(Math.Min(1200, wa.Width - 60), Math.Min(900, wa.Height - 60));
            StartPosition = FormStartPosition.CenterScreen;
            web = new Microsoft.Web.WebView2.WinForms.WebView2 { Dock = DockStyle.Fill };
            Controls.Add(web);
            Load += async (s, e) => await Init();
        }

        async System.Threading.Tasks.Task Init()
        {
            try
            {
                var env = await Microsoft.Web.WebView2.Core.CoreWebView2Environment.CreateAsync(null, Path.Combine(Program.LocalDir, "TimmaWebView2"));
                await web.EnsureCoreWebView2Async(env);
                var core = web.CoreWebView2;
                core.Settings.AreDevToolsEnabled = false;
                if (wipe) await core.Profile.ClearBrowsingDataAsync();
                core.NewWindowRequested += (s, e) => { e.Handled = true; core.Navigate(e.Uri); };
                core.DocumentTitleChanged += (s, e) => { if (added == 0) Text = "Timma"; };
                core.DownloadStarting += (s, e) =>
                {
                    string name = Path.GetFileName(e.ResultFilePath);
                    string dir = Path.Combine(Path.GetTempPath(), "HemmaTimma");
                    Directory.CreateDirectory(dir);
                    string tmp = Path.Combine(dir, Guid.NewGuid().ToString("N") + ".tmp");
                    e.ResultFilePath = tmp;
                    e.Handled = true;
                    var op = e.DownloadOperation;
                    op.StateChanged += (s2, e2) =>
                    {
                        if (op.State == Microsoft.Web.WebView2.Core.CoreWebView2DownloadState.InProgress) return;
                        try { if (op.State == Microsoft.Web.WebView2.Core.CoreWebView2DownloadState.Completed) Add(name, File.ReadAllBytes(tmp)); } catch { }
                        try { File.Delete(tmp); } catch { }
                    };
                };
                core.WebResourceResponseReceived += async (s, e) =>
                {
                    try
                    {
                        var h = e.Response.Headers;
                        if (!h.Contains("Content-Type") || h.GetHeader("Content-Type").IndexOf("pdf", StringComparison.OrdinalIgnoreCase) < 0) return;
                        string cd = h.Contains("Content-Disposition") ? h.GetHeader("Content-Disposition") : "";
                        var mt = System.Text.RegularExpressions.Regex.Match(cd, "filename\\*?=(?:UTF-8'')?\"?([^\";]+)");
                        string name = mt.Success ? Uri.UnescapeDataString(mt.Groups[1].Value) : Path.GetFileName(new Uri(e.Request.Uri).AbsolutePath);
                        using (var st = await e.Response.GetContentAsync())
                        {
                            if (st == null) return;
                            using (var ms = new MemoryStream()) { st.CopyTo(ms); Add(name, ms.ToArray()); }
                        }
                    }
                    catch { }
                };
                core.Navigate(start);
            }
            catch (Exception ex)
            {
                MessageBox.Show(this, "Timma ei auennut: " + ex.Message, Text, MessageBoxButtons.OK, MessageBoxIcon.Error);
                Close();
            }
        }

        void Add(string name, byte[] data)
        {
            if (data == null || data.Length < 5 || data[0] != '%' || data[1] != 'P' || data[2] != 'D' || data[3] != 'F') return;
            string key;
            using (var sha = SHA256.Create()) key = Convert.ToBase64String(sha.ComputeHash(data));
            if (!seen.Add(key)) return;
            if (string.IsNullOrWhiteSpace(name)) name = "timma.pdf";
            if (!name.EndsWith(".pdf", StringComparison.OrdinalIgnoreCase)) name += ".pdf";
            main.Js("window.hemmaTimmaPdfs&&hemmaTimmaPdfs([{name:" + Json.Serialize(name) + ",data:'" + Convert.ToBase64String(data) + "'}])");
            added++;
            Text = "Timma · lisätty laskuriin " + added + " · " + name;
        }

        public async void Logout()
        {
            try { await web.CoreWebView2.Profile.ClearBrowsingDataAsync(); seen.Clear(); added = 0; Text = "Timma"; web.CoreWebView2.Navigate(start); } catch { }
        }
    }

    [ClassInterface(ClassInterfaceType.AutoDual)]
    [ComVisible(true)]
    public class Bridge
    {
        readonly MainForm form;
        static readonly JavaScriptSerializer Json = new JavaScriptSerializer { MaxJsonLength = int.MaxValue };
        static string ConfigFile => Path.Combine(Program.DataDir, "asetukset.json");
        static string AccountFile => Path.Combine(Program.DataDir, "tili.json");
        static readonly byte[] Entropy = Encoding.UTF8.GetBytes("HemmaLaskuri");

        public Bridge(MainForm f) { form = f; }

        static string Q(string s) => Json.Serialize(s ?? "");

        // ---------- settings ----------

        /// Saved settings, or on first run hemma-asetukset.json next to the program. Empty string = none.
        public string loadConfig()
        {
            try
            {
                if (File.Exists(ConfigFile)) return File.ReadAllText(ConfigFile, Encoding.UTF8);
                string first = Path.Combine(Path.GetDirectoryName(Application.ExecutablePath), "hemma-asetukset.json");
                if (File.Exists(first))
                {
                    string text = File.ReadAllText(first, Encoding.UTF8);
                    var d = Json.Deserialize<Dictionary<string, object>>(text);
                    if (d.ContainsKey("acct") && d["acct"] is Dictionary<string, object> a)
                    {
                        var acc = ReadAccount();
                        foreach (var k in new[] { "user", "host", "port" })
                            if (a.ContainsKey(k) && string.IsNullOrEmpty(acc.ContainsKey(k) ? acc[k] : null)) acc[k] = Convert.ToString(a[k]);
                        WriteAccount(acc);
                    }
                    return text;
                }
            }
            catch { }
            return "";
        }

        public void saveConfig(string json)
        {
            try { string tmp = ConfigFile + ".tmp"; File.WriteAllText(tmp, json, new UTF8Encoding(false)); if (File.Exists(ConfigFile)) File.Delete(ConfigFile); File.Move(tmp, ConfigFile); } catch { }
        }

        /// Lets the user save the settings (without the password) to a file, for another computer.
        public string exportConfig(string json)
        {
            string result = "";
            form.Invoke((Action)(() =>
            {
                using (var d = new SaveFileDialog { FileName = "hemma-asetukset.json", Filter = "Asetukset (*.json)|*.json", Title = "Vie asetukset" })
                {
                    d.InitialDirectory = Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments);
                    if (d.ShowDialog(form) == DialogResult.OK) { File.WriteAllText(d.FileName, json, new UTF8Encoding(false)); result = d.FileName; }
                }
            }));
            return result;
        }

        // ---------- save folder ----------

        public string defaultFolder() => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments), "Hemma");

        public string pickFolder(string current)
        {
            string result = "";
            form.Invoke((Action)(() =>
            {
                using (var d = new FolderBrowserDialog { Description = "Mihin kansioon laskelmat tallennetaan? Jokaiselle kuukaudelle tehdään oma alikansio.", ShowNewFolderButton = true })
                {
                    if (!string.IsNullOrEmpty(current) && Directory.Exists(current)) d.SelectedPath = current;
                    if (d.ShowDialog(form) == DialogResult.OK) result = d.SelectedPath;
                }
            }));
            return result;
        }

        string Folder(string baseDir, string sub)
        {
            string b = string.IsNullOrWhiteSpace(baseDir) ? defaultFolder() : baseDir.Trim();
            try { if (!Directory.Exists(b)) Directory.CreateDirectory(b); } catch { b = defaultFolder(); }
            string dir = string.IsNullOrEmpty(sub) ? b : Path.Combine(b, sub);
            Directory.CreateDirectory(dir);
            return dir;
        }

        static string SafeName(string n) => string.Join("_", n.Split(Path.GetInvalidFileNameChars()));

        /// Saves files {folder, sub, files:[{name,b64}], open} and returns the folder path (or "!error").
        public string saveFiles(string json)
        {
            try
            {
                var o = Json.Deserialize<Dictionary<string, object>>(json);
                string dir = Folder(Str(o, "folder"), Str(o, "sub"));
                foreach (Dictionary<string, object> f in (System.Collections.IEnumerable)o["files"])
                    File.WriteAllBytes(Path.Combine(dir, SafeName(Str(f, "name"))), Convert.FromBase64String(Str(f, "b64")));
                if (o.ContainsKey("open") && o["open"] is bool b && b) Process.Start("explorer.exe", "\"" + dir + "\"");
                return dir;
            }
            catch (Exception e) { return "!" + e.Message; }
        }

        public void openFolder(string baseDir, string sub)
        {
            try { Process.Start("explorer.exe", "\"" + Folder(baseDir, sub) + "\""); } catch { }
        }

        // Android compatibility: per-card "share" saves that card's attachments and opens the folder.
        public void openTimma(string url) { form.BeginInvoke((Action)(() => form.OpenTimma(url))); }
        public void timmaLogout(string origin) { form.BeginInvoke((Action)(() => form.TimmaLogout())); }

        public void share(string json) { }
        public void archive(string json) { }

        // ---------- mail account (password encrypted with Windows DPAPI for this user only) ----------

        static Dictionary<string, string> ReadAccount()
        {
            try { if (File.Exists(AccountFile)) return Json.Deserialize<Dictionary<string, string>>(File.ReadAllText(AccountFile)); } catch { }
            return new Dictionary<string, string>();
        }

        static void WriteAccount(Dictionary<string, string> a) { File.WriteAllText(AccountFile, Json.Serialize(a)); }

        /// The password saved by the older Laheta.cmd program (PowerShell Export-Clixml), if any.
        static string OldLahetaPassword(out string user)
        {
            user = null;
            try
            {
                string f = Path.Combine(Program.DataDir, "tunnukset.xml");
                if (!File.Exists(f)) return null;
                var x = new XmlDocument(); x.Load(f);
                var ns = new XmlNamespaceManager(x.NameTable); ns.AddNamespace("p", "http://schemas.microsoft.com/powershell/2004/04");
                user = x.SelectSingleNode("//p:S[@N='UserName']", ns)?.InnerText;
                string hex = x.SelectSingleNode("//p:SS[@N='Password']", ns)?.InnerText;
                if (string.IsNullOrEmpty(hex)) return null;
                var bytes = Enumerable.Range(0, hex.Length / 2).Select(i => Convert.ToByte(hex.Substring(i * 2, 2), 16)).ToArray();
                return Encoding.Unicode.GetString(ProtectedData.Unprotect(bytes, null, DataProtectionScope.CurrentUser));
            }
            catch { return null; }
        }

        static string Password()
        {
            var a = ReadAccount();
            if (a.ContainsKey("pass") && !string.IsNullOrEmpty(a["pass"]))
                try { return Encoding.UTF8.GetString(ProtectedData.Unprotect(Convert.FromBase64String(a["pass"]), Entropy, DataProtectionScope.CurrentUser)); } catch { }
            string old = OldLahetaPassword(out _);
            if (!string.IsNullOrEmpty(old))
            {
                a["pass"] = Convert.ToBase64String(ProtectedData.Protect(Encoding.UTF8.GetBytes(old), Entropy, DataProtectionScope.CurrentUser));
                WriteAccount(a);
            }
            return old ?? "";
        }

        public bool hasPassword() => Password().Length > 0;

        public string getAccount()
        {
            var a = ReadAccount();
            var o = new Dictionary<string, string>();
            foreach (var k in new[] { "user", "host", "port" }) if (a.ContainsKey(k) && !string.IsNullOrEmpty(a[k])) o[k] = a[k];
            if (!o.ContainsKey("user")) { OldLahetaPassword(out string u); if (!string.IsNullOrEmpty(u)) o["user"] = u; }
            return Json.Serialize(o);
        }

        public void setAccount(string user, string pass, string host, string port)
        {
            var a = ReadAccount();
            a["user"] = (user ?? "").Trim(); a["host"] = (host ?? "").Trim(); a["port"] = (port ?? "").Trim();
            if (!string.IsNullOrWhiteSpace(pass))
                a["pass"] = Convert.ToBase64String(ProtectedData.Protect(Encoding.UTF8.GetBytes(pass.Replace(" ", "").Trim()), Entropy, DataProtectionScope.CurrentUser));
            WriteAccount(a);
        }

        public void clearPassword()
        {
            var a = ReadAccount(); a.Remove("pass"); WriteAccount(a);
            try { File.Delete(Path.Combine(Program.DataDir, "tunnukset.xml")); } catch { }
        }

        // ---------- sending ----------

        static string Str(Dictionary<string, object> d, string k) => d.ContainsKey(k) && d[k] != null ? Convert.ToString(d[k]) : "";

        static void AddList(MailAddressCollection c, string list)
        {
            foreach (var s in (list ?? "").Split(new[] { ',', ';' }, StringSplitOptions.RemoveEmptyEntries))
                if (s.Trim().Length > 0) c.Add(s.Trim());
        }

        /// Sends every message in order; reports each result back with hemmaSendResult / hemmaSendDone.
        public void sendAll(string json)
        {
            new Thread(() =>
            {
                int ok = 0, fail = 0;
                try
                {
                    var acc = ReadAccount();
                    string user = acc.ContainsKey("user") ? acc["user"] : "";
                    if (string.IsNullOrEmpty(user)) { OldLahetaPassword(out user); user = user ?? ""; }
                    string host = acc.ContainsKey("host") && acc["host"] != "" ? acc["host"] : "smtp.mail.me.com";
                    int port = acc.ContainsKey("port") && int.TryParse(acc["port"], out int p) ? p : 587;
                    string pass = Password();
                    ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
                    var data = Json.Deserialize<Dictionary<string, object>>(json);
                    string fromName = Str(data, "fromName");
                    bool selfCopy = data.ContainsKey("selfCopy") && data["selfCopy"] is bool b && b;
                    using (var smtp = new SmtpClient(host, port) { EnableSsl = true, Credentials = new NetworkCredential(user, pass), Timeout = 120000 })
                    {
                        foreach (Dictionary<string, object> m in (System.Collections.IEnumerable)data["messages"])
                        {
                            string id = Str(m, "id");
                            try
                            {
                                using (var mail = new MailMessage())
                                {
                                    mail.From = string.IsNullOrEmpty(fromName) ? new MailAddress(user) : new MailAddress(user, fromName, Encoding.UTF8);
                                    AddList(mail.To, Str(m, "to"));
                                    AddList(mail.CC, Str(m, "cc"));
                                    if (selfCopy) AddList(mail.Bcc, user);
                                    mail.Subject = Str(m, "subject"); mail.SubjectEncoding = Encoding.UTF8;
                                    mail.Body = Str(m, "body"); mail.BodyEncoding = Encoding.UTF8;
                                    foreach (Dictionary<string, object> f in (System.Collections.IEnumerable)m["files"])
                                    {
                                        var att = new Attachment(new MemoryStream(Convert.FromBase64String(Str(f, "b64"))), Str(f, "name"), "application/pdf");
                                        att.NameEncoding = Encoding.UTF8;
                                        mail.Attachments.Add(att);
                                    }
                                    smtp.Send(mail);
                                }
                                ok++;
                                form.Js("hemmaSendResult(" + Q(id) + ",true,'')");
                            }
                            catch (Exception e)
                            {
                                fail++;
                                form.Js("hemmaSendResult(" + Q(id) + ",false," + Q(Explain(e)) + ")");
                                if (IsAuth(e)) break;
                            }
                        }
                    }
                }
                catch (Exception e)
                {
                    fail = Math.Max(fail, 1);
                    form.Js("document.getElementById('sendnote').textContent=" + Q("Yhteys postipalvelimeen ei onnistunut: " + Explain(e)));
                }
                form.Js("hemmaSendDone(" + ok + "," + fail + ")");
            }) { IsBackground = true }.Start();
        }

        static bool IsAuth(Exception e)
        {
            string m = (e.Message + " " + e.InnerException?.Message).ToLowerInvariant();
            return m.Contains("5.7") || m.Contains("535") || m.Contains("auth");
        }

        static string Explain(Exception e)
        {
            string m = e.Message + (e.InnerException != null ? " (" + e.InnerException.Message + ")" : "");
            if (IsAuth(e)) return "kirjautuminen hylättiin, tarkista lähettäjän osoite ja sovelluskohtainen salasana";
            if (e is FormatException) return "virheellinen sähköpostiosoite";
            if (e is SmtpException && e.InnerException is WebException) return "ei verkkoyhteyttä postipalvelimeen";
            return m;
        }
    }
}
