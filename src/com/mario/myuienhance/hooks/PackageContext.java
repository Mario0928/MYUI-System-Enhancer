package com.mario.myuienhance.hooks;

public final class PackageContext {
    public final String packageName;
    public final String processName;
    public final ClassLoader classLoader;

    public PackageContext(String packageName, String processName, ClassLoader classLoader) {
        this.packageName = packageName;
        this.processName = processName;
        this.classLoader = classLoader;
    }
}
