package com.openggf.editor.desktop;

import com.openggf.control.InputHandler;
import com.openggf.editor.FileDialogs;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The computer's file windows as a test plays them: none open until it says there are any, and it gives the answers. */
final class FileWindows implements FileDialogs {
    final List<Request> asked = new ArrayList<>();
    boolean available;
    private Answer answer;

    @Override public boolean open(Request request, Answer to) {
        if (!available || answer != null) return false;
        asked.add(request);
        answer = to;
        return true;
    }

    void choose(Path path, boolean replace) { var to = answer; answer = null; to.chosen(path, replace); }
    void none(None why) { var to = answer; answer = null; to.none(why); }

    @Override public boolean waiting() { return answer != null; }
    @Override public void leave() { if (answer != null) none(None.LEFT); }
    @Override public boolean tick(InputHandler input) { return waiting(); }
}
