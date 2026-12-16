package com.apptamer.app;

interface IShellService {
    // Reserved by Shizuku: called when the service should exit.
    void destroy() = 16777114;

    // Runs a shell command as the ADB shell user and streams stdout+stderr back
    // through a pipe (pipes avoid the 1 MB binder limit for big outputs like batterystats).
    ParcelFileDescriptor run(String command) = 1;
}
