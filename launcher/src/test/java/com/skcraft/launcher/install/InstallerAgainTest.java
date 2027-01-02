package com.skcraft.launcher.install;

import com.skcraft.launcher.Launcher;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** 01.01.2027, тікет #808: битий файл модлоадера прибрано, тож усі кроки проходять ще раз, але лише один. */
public class InstallerAgainTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static InstallTask task(final int[] runs, final int failures) {
        return new InstallTask() {
            @Override
            public void execute(Launcher launcher) throws Exception {
                if (++runs[0] <= failures) throw new ProcessorTask.BrokenInput(new java.util.zip.ZipException("invalid stored block lengths"), "x");
            }

            @Override
            public double getProgress() {
                return 0;
            }

            @Override
            public String getStatus() {
                return "";
            }
        };
    }

    @Test
    public void runsOnceMore() throws Exception {
        int[] first = {0}, second = {0};
        Installer i = new Installer(tmp.newFolder());
        i.queueLate(task(first, 0));
        i.queueLate(task(second, 1));
        i.executeLate(null);
        assertEquals(2, first[0]);
        assertEquals(2, second[0]);

        int[] bad = {0};
        Installer never = new Installer(tmp.newFolder());
        never.queueLate(task(bad, 9));
        try {
            never.executeLate(null);
            fail();
        } catch (ProcessorTask.BrokenInput e) {
            assertEquals(2, bad[0]);
        }
    }
}
