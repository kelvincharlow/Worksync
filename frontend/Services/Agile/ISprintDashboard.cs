
using Worksync.Frontend.Models.Agile;
using Worksync.Frontend.Models.WorkItems.Api;

namespace Worksync.Frontend.Services.Agile;

public interface ISprintDashboardService
{
    Task<SprintDashboardModel> GetDashboardAsync(Guid projectId);

    Task MoveTaskAsync(Guid taskId, WorkItemStatus newStatus);

    Task StartFocusModeAsync(int durationMinutes);
}
