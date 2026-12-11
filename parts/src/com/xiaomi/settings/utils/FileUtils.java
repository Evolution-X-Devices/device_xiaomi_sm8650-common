/*
 * Copyright (C) 2016 The CyanogenMod Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.utils;

import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

public final class FileUtils {
    private static final String TAG = "XiaomiPartsFileUtils";

    private FileUtils() {
    }

    /**
     * Reads the first line of text from the given file, or returns null on failure.
     */
    public static String readOneLine(String fileName) {
        try (BufferedReader reader = new BufferedReader(new FileReader(fileName), 512)) {
            return reader.readLine();
        } catch (FileNotFoundException e) {
            Log.w(TAG, "No such file " + fileName + " for reading", e);
        } catch (IOException e) {
            Log.e(TAG, "Could not read from file " + fileName, e);
        }
        return null;
    }

    /**
     * Writes the given string to the given file. Returns true on success.
     */
    public static boolean writeLine(String fileName, String value) {
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(fileName))) {
            writer.write(value);
            return true;
        } catch (FileNotFoundException e) {
            Log.w(TAG, "No such file " + fileName + " for writing", e);
        } catch (IOException e) {
            Log.e(TAG, "Could not write to file " + fileName, e);
        }
        return false;
    }
}
