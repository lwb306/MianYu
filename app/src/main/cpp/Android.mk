LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := miyu_ja
LOCAL_SRC_FILES := japanese.cpp
LOCAL_CPP_FEATURES := exceptions
LOCAL_CPPFLAGS := -std=c++17 -O3 -fno-math-errno -ffp-contract=off -fvisibility=hidden -Wall -Wextra
include $(BUILD_SHARED_LIBRARY)
