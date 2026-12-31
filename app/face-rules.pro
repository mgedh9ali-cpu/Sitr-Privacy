# ML Kit discovers these manifest registrations by name and invokes their
# no-argument constructors reflectively. Keep the constructors in full mode.
-keep class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
