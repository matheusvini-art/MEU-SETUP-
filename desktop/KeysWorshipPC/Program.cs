using System.Text;

namespace KeysWorshipPC;

internal static class Program
{
    private static readonly string LogDirectory = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "KeysWorshipPC");
    private static string LogPath => Path.Combine(LogDirectory, "startup.log");

    [STAThread]
    private static void Main()
    {
        Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
        Application.ThreadException += (_, eventArgs) =>
        {
            WriteLog("UI thread", eventArgs.Exception);
            ShowError(eventArgs.Exception);
        };
        AppDomain.CurrentDomain.UnhandledException += (_, eventArgs) =>
        {
            if (eventArgs.ExceptionObject is Exception exception)
                WriteLog("AppDomain", exception);
            else
                WriteText("AppDomain", Convert.ToString(eventArgs.ExceptionObject) ?? "Erro desconhecido");
        };
        TaskScheduler.UnobservedTaskException += (_, eventArgs) =>
        {
            WriteLog("Task", eventArgs.Exception);
            eventArgs.SetObserved();
        };

        try
        {
            ApplicationConfiguration.Initialize();
            WriteText("Startup", "Iniciando Keys Worship Desktop");
            Application.Run(new MainForm());
            WriteText("Shutdown", "Aplicativo encerrado normalmente");
        }
        catch (Exception exception)
        {
            WriteLog("Main", exception);
            ShowError(exception);
        }
    }

    private static void WriteLog(string source, Exception exception) =>
        WriteText(source, exception.ToString());

    private static void WriteText(string source, string message)
    {
        try
        {
            Directory.CreateDirectory(LogDirectory);
            File.AppendAllText(
                LogPath,
                $"[{DateTime.Now:yyyy-MM-dd HH:mm:ss.fff}] {source}{Environment.NewLine}{message}{Environment.NewLine}{Environment.NewLine}",
                Encoding.UTF8);
        }
        catch
        {
            // A gravação do diagnóstico nunca deve derrubar o aplicativo.
        }
    }

    private static void ShowError(Exception exception)
    {
        try
        {
            MessageBox.Show(
                "O Keys Worship encontrou um erro e registrou o diagnóstico em:" +
                Environment.NewLine + LogPath + Environment.NewLine + Environment.NewLine +
                exception.Message,
                "Keys Worship Desktop",
                MessageBoxButtons.OK,
                MessageBoxIcon.Error);
        }
        catch
        {
            // Evita uma segunda falha durante a exibição do erro original.
        }
    }
}
