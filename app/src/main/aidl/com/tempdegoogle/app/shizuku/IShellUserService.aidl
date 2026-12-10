package com.tempdegoogle.app.shizuku;

interface IShellUserService {
    void destroy() = 16777114;
    String setPackageEnabled(String packageName, int userId, boolean enable) = 1;
    String setWorkProfileRunning(int userId, boolean running) = 2;
    String removeWorkProfile(int userId) = 3;
}
