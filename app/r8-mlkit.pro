# ML Kit discovers these registrars by name and calls their no-argument constructors.
-keep,allowoptimization class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
