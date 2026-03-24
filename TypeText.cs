using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;

/// <summary>
/// Reads UTF-8 text lines from stdin and types them into the active window
/// via SendInput with KEYEVENTF_UNICODE. No clipboard is used.
/// Compiled as /target:winexe to avoid console window flicker.
/// </summary>
class TypeText {
    const uint INPUT_KEYBOARD = 1;
    const uint KEYEVENTF_UNICODE = 0x0004;
    const uint KEYEVENTF_KEYUP = 0x0002;

    [StructLayout(LayoutKind.Explicit, Size = 40)]
    struct INPUT {
        [FieldOffset(0)]  public uint type;
        [FieldOffset(8)]  public ushort wVk;
        [FieldOffset(10)] public ushort wScan;
        [FieldOffset(12)] public uint dwFlags;
        [FieldOffset(16)] public uint time;
        [FieldOffset(24)] public IntPtr dwExtraInfo;
    }

    [DllImport("user32.dll", SetLastError = true)]
    static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

    [DllImport("kernel32.dll")]
    static extern IntPtr GetStdHandle(int nStdHandle);

    const int STD_INPUT_HANDLE = -10;

    static void TypeChar(char c, INPUT[] buf) {
        buf[0].type = INPUT_KEYBOARD;
        buf[0].wVk = 0;
        buf[0].wScan = (ushort)c;
        buf[0].dwFlags = KEYEVENTF_UNICODE;
        buf[0].time = 0;
        buf[0].dwExtraInfo = IntPtr.Zero;

        buf[1].type = INPUT_KEYBOARD;
        buf[1].wVk = 0;
        buf[1].wScan = (ushort)c;
        buf[1].dwFlags = KEYEVENTF_UNICODE | KEYEVENTF_KEYUP;
        buf[1].time = 0;
        buf[1].dwExtraInfo = IntPtr.Zero;

        SendInput(2, buf, Marshal.SizeOf(typeof(INPUT)));
    }

    static void TypeString(string text) {
        if (string.IsNullOrEmpty(text)) return;
        INPUT[] buf = new INPUT[2];
        foreach (char c in text) {
            TypeChar(c, buf);
        }
    }

    static void Main() {
        // For winexe target, Console.In may not work. Use raw stdin handle.
        IntPtr hStdin = GetStdHandle(STD_INPUT_HANDLE);
        if (hStdin == IntPtr.Zero || hStdin == (IntPtr)(-1)) return;

        // Wrap stdin as a stream reader
        Stream stdinStream = Console.OpenStandardInput();
        StreamReader reader = new StreamReader(stdinStream, Encoding.UTF8);

        string line;
        while ((line = reader.ReadLine()) != null) {
            TypeString(line);
        }
    }
}
