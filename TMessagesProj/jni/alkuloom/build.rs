fn main() {
    println!("cargo:rerun-if-changed=loom_jni.c");
    println!("cargo:rerun-if-changed=../loom-rs/include/loom.h");
    let mut build = cc::Build::new();
    build.file("loom_jni.c").include("../loom-rs/include").flag("-std=c11").flag("-Wall").flag("-fvisibility=hidden");
    if std::env::var("CARGO_FEATURE_COMPILER").is_ok() {
        build.define("ALKULOOM_COMPILER", "1");
    }
    build.compile("alkuloomjni");
    println!("cargo:rustc-link-lib=log");
    // phones with 16 KB memory pages (Android 15 and later) refuse a library aligned to 4 KB
    println!("cargo:rustc-link-arg-cdylib=-Wl,-z,max-page-size=16384");
}
