/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

/** Le pide a Android que haga la copia aunque la app esté cerrada: cada ciertas horas, cuando regresa el internet o cuando hay Wi-Fi. */
public final class CloudJob extends JobService {

    /* No deben coincidir con los de Telegram ni con los de sus librerías */
    private static final int PERIODIC = 74131;
    private static final int SOON = 74132;
    private static final int WIFI = 74133;

    private static final long EVERY = 6 * 60 * 60_000L;
    static final long RETRY = 10 * 60_000L;

    @Override
    public boolean onStartJob(JobParameters params) {
        ApplicationLoader.postInitApplication();
        AndroidUtilities.runOnUIThread(() -> Cloud.onJob(() -> jobFinished(params, false)));
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // se quedó sin internet o sin tiempo: que lo vuelva a intentar
    }

    private static JobScheduler getScheduler() {
        return (JobScheduler) ApplicationLoader.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE);
    }

    private static void schedule(int id, long wait, int network) {
        final JobInfo.Builder job = new JobInfo.Builder(id, new ComponentName(ApplicationLoader.applicationContext, CloudJob.class)).setRequiredNetworkType(network).setPersisted(true);
        if (id == PERIODIC) {
            job.setPeriodic(wait);
        } else {
            job.setMinimumLatency(wait);
        }
        try {
            getScheduler().schedule(job.build());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Si ya estaba pedida la deja como va: volver a pedirla empezaría la cuenta otra vez. */
    static void schedulePeriodic() {
        for (JobInfo job : getScheduler().getAllPendingJobs()) {
            if (job.getId() == PERIODIC) {
                return;
            }
        }
        schedule(PERIODIC, EVERY, JobInfo.NETWORK_TYPE_ANY);
    }

    static void scheduleSoon(long wait) {
        schedule(SOON, wait, JobInfo.NETWORK_TYPE_ANY);
    }

    static void cancelSoon() {
        getScheduler().cancel(SOON);
    }

    static void setWaitingForWifi(boolean waiting) {
        if (waiting) {
            schedule(WIFI, RETRY, JobInfo.NETWORK_TYPE_UNMETERED); // no de inmediato: así nunca se queda dando vueltas
        } else {
            getScheduler().cancel(WIFI);
        }
    }

    static void cancel() {
        for (int id : new int[]{PERIODIC, SOON, WIFI}) {
            getScheduler().cancel(id);
        }
    }
}
