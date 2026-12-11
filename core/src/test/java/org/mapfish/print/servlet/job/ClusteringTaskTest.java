package org.mapfish.print.servlet.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mapfish.print.AbstractMapfishSpringTest;
import org.mapfish.print.Constants;
import org.mapfish.print.config.access.AlwaysAllowAssertion;
import org.mapfish.print.servlet.ClusteredMapPrinterServletTest;
import org.mapfish.print.servlet.MapPrinterServlet;
import org.mapfish.print.servlet.job.impl.ThreadPoolJobManager;
import org.mapfish.print.wrapper.json.PJsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;

@ContextConfiguration(locations = {ClusteredMapPrinterServletTest.CLUSTERED_CONTEXT})
@DirtiesContext
public class ClusteringTaskTest extends AbstractMapfishSpringTest {

  private static final Logger LOGGER = LoggerFactory.getLogger(ClusteringTaskTest.class);
  private static final List<String> JOB_IDS =
      List.of("first job", "second job", "third job", "fourth job");
  // Fail with a diagnostic before the JUnit timeout kicks in.
  private static final long MAX_WAIT_MILLIS = TimeUnit.SECONDS.toMillis(50);
  private static final long POLL_INTERVAL_MILLIS = 100;

  TestJobManager jobMan1;
  TestJobManager jobMan2;
  @Autowired private ApplicationContext context;

  @BeforeEach
  public void setup() {
    // Implies dirtiesContext.
    context.getBean(ThreadPoolJobManager.class).shutdown();

    jobMan1 = new TestJobManager("uno");
    jobMan2 = new TestJobManager("duo");
  }

  @AfterEach
  public void tearDown() {
    // The managers poll the shared registry: stop them so they don't claim other tests' jobs.
    if (jobMan1 != null) {
      jobMan1.shutdown();
    }
    if (jobMan2 != null) {
      jobMan2.shutdown();
    }
  }

  @Test
  @Timeout(value = 60000, unit = TimeUnit.MILLISECONDS)
  public void testRun() throws Exception {
    LOGGER.error("Starting jobs");

    PJsonObject requestData =
        new PJsonObject(
            new JSONObject(
                "{"
                    // App
                    + "\""
                    + MapPrinterServlet.JSON_APP
                    + "\": \"default\", "
                    // Output format
                    + "\""
                    + MapPrinterServlet.JSON_OUTPUT_FORMAT
                    + "\": \"pdf\", "
                    // Layout
                    + "\""
                    + Constants.JSON_LAYOUT_KEY
                    + "\": \"A4 Landscape\""
                    + "}"),
            "job");
    for (String jobId : JOB_IDS) {
      jobMan1.submit(
          new PrintJobEntry(
              jobId, requestData, System.currentTimeMillis(), new AlwaysAllowAssertion()));
    }

    waitUntilAllJobsAreDone();

    LOGGER.error("All jobs are done: {}", describeJobs());

    // verify each job was run only once
    assertEquals(
        JOB_IDS.size(), jobMan1.getJobsRun() + jobMan2.getJobsRun(), "Jobs run: " + describeJobs());

    // verify each job manager ran some jobs
    assertTrue(jobMan1.getJobsRun() > 0, "Jobs run: " + describeJobs());
    assertTrue(jobMan2.getJobsRun() > 0, "Jobs run: " + describeJobs());
  }

  private void waitUntilAllJobsAreDone() throws InterruptedException, NoSuchReferenceException {
    final long deadline = System.currentTimeMillis() + MAX_WAIT_MILLIS;
    while (!allJobsDone()) {
      if (System.currentTimeMillis() > deadline) {
        fail("Not all jobs are done after " + MAX_WAIT_MILLIS + " ms: " + describeJobs());
      }
      Thread.sleep(POLL_INTERVAL_MILLIS);
    }
  }

  private boolean allJobsDone() throws NoSuchReferenceException {
    for (String jobId : JOB_IDS) {
      if (!jobMan2.getStatus(jobId).isDone()) {
        return false;
      }
    }
    return true;
  }

  private String describeJobs() {
    final StringBuilder description = new StringBuilder();
    for (String jobId : JOB_IDS) {
      description.append("\n\t").append(jobId).append(": ");
      try {
        final PrintJobStatus status = jobMan2.getStatus(jobId);
        description.append(status.getStatus());
        if (status.getError() != null) {
          description.append(" (error: ").append(status.getError()).append(")");
        }
      } catch (Exception e) {
        description.append("cannot get status: ").append(e);
      }
    }
    description
        .append("\n\tcreated by uno: ")
        .append(jobMan1.jobsCreated)
        .append(", run by uno: ")
        .append(jobMan1.jobsRunIds)
        .append("\n\tcreated by duo: ")
        .append(jobMan2.jobsCreated)
        .append(", run by duo: ")
        .append(jobMan2.jobsRunIds);
    return description.toString();
  }

  private class TestJobManager extends ThreadPoolJobManager {
    private final String name;
    private final AtomicInteger jobsRun = new AtomicInteger();
    private final Queue<String> jobsCreated = new ConcurrentLinkedQueue<>();
    private final Queue<String> jobsRunIds = new ConcurrentLinkedQueue<>();

    public TestJobManager(String name) {
      initForTesting(ClusteringTaskTest.this.context);
      setClustered(true);
      setMaxNumberOfRunningPrintJobs(1);
      this.name = name;
    }

    protected PrintJob createJob(final PrintJobEntry entry) {
      LOGGER.error("createJob {} on {}", entry.getReferenceId(), name);
      jobsCreated.add(entry.getReferenceId());
      PrintJob job =
          new PrintJob() {
            @Override
            protected PrintJobResult createResult(
                String fileName, String fileExtension, String mimeType) {
              return null;
            }

            @Override
            public PrintJobResult call() throws Exception {
              LOGGER.error(getEntry().getReferenceId() + " is being run by jobman " + name);
              jobsRunIds.add(getEntry().getReferenceId());
              jobsRun.incrementAndGet();
              return super.call();
            }
          };
      job.initForTesting(ClusteringTaskTest.this.context);
      job.setEntry(entry);
      job.setSecurityContext(SecurityContextHolder.getContext());
      return job;
    }

    public final int getJobsRun() {
      return jobsRun.get();
    }
  }
}
