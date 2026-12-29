# Rules for the minified release builds. The libraries bring their own; add one here only for what R8
# is seen to break in `./scripts/dev.sh android --static`, and say what it was.

# Shizuku creates it by its name, in a process of its own. No code of the app calls the constructor, so R8 would drop it.
-keep class org.iloni.swell.service.DumpGrantService { <init>(); }
