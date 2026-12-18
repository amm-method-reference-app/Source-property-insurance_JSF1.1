package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Validate;
import demo.pi.service.TaskService;

/** Open and overdue tasks, create and complete. Managed bean "taskBean". */
public class TaskBean extends BaseBean {
    private String assignedTo = "";
    private boolean overdueOnly;
    private List tasks = new ArrayList();
    private Map taskForm = new HashMap();
    private String taskId = "";

    public TaskBean() {
        taskForm.put("task_kind", "FOLLOW_UP");
        taskForm.put("due_on", today());
    }

    /** Loads the list once per request; returns "". */
    public String getReadyTasks() {
        if (!firstInRequest("tasks") || !can(Const.P_TASK_WRITE)) {
            return "";
        }
        try {
            if (overdueOnly) {
                tasks = nonNullList(TaskService.overdue(ctx(), date(today(), "Today")));
            } else {
                tasks = nonNullList(TaskService.listOpen(ctx(), assignedTo));
            }
        } catch (RuntimeException e) {
            tasks = new ArrayList();
            fail(e);
        }
        return "";
    }

    public String refresh() {
        return null;
    }

    public String create() {
        if (!guard()) {
            return null;
        }
        try {
            Map in = new HashMap();
            in.put("title", text(taskForm.get("title")));
            in.put("task_kind", text(taskForm.get("task_kind")));
            in.put("due_on", date(text(taskForm.get("due_on")), "Due date"));
            in.put("assigned_to", optional(taskForm.get("assigned_to")));
            String rt = text(taskForm.get("related_type"));
            in.put("related_type", rt.length() == 0 ? null : rt);
            String rid = text(taskForm.get("related_id"));
            if (rid.length() > 0) {
                in.put("related_id", new Long(Validate.id(rid, "Related id")));
            }
            TaskService.create(ctx(), in);
            String due = text(taskForm.get("due_on"));
            taskForm = new HashMap();
            taskForm.put("task_kind", "FOLLOW_UP");
            taskForm.put("due_on", due);
            info("Task created.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String complete() {
        if (!guard()) {
            return null;
        }
        try {
            String clicked = param("tid");
            if (clicked.length() > 0) {
                taskId = clicked;
            }
            TaskService.complete(ctx(), Validate.id(taskId, "Task"));
            info("Task completed.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String getAssignedTo() {
        return assignedTo;
    }

    public void setAssignedTo(String assignedTo) {
        this.assignedTo = assignedTo == null ? "" : assignedTo.trim();
    }

    public boolean isOverdueOnly() {
        return overdueOnly;
    }

    public void setOverdueOnly(boolean overdueOnly) {
        this.overdueOnly = overdueOnly;
    }

    public List getTasks() {
        return tasks;
    }

    public Map getTaskForm() {
        return taskForm;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId == null ? "" : taskId.trim();
    }
}
