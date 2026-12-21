# The HEV submodule supplies the tunnel, not its fire-and-forget JNI wrapper.
BIRDSOCKS_JNI := $(call my-dir)
include $(BIRDSOCKS_JNI)/byedpi/Android.mk
include $(BIRDSOCKS_JNI)/hev-android.mk
