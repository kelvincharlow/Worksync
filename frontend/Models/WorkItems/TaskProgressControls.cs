using ApiStatus = Worksync.Frontend.Models.WorkItems.Api.WorkItemStatus;
using ApiType = Worksync.Frontend.Models.WorkItems.Api.WorkItemType;
using Worksync.Frontend.Models.WorkItems.Api;
namespace Worksync.Frontend.Models.WorkItems;

public static class TaskProgressControls
{
    public static bool CanProgress(WorkItemResponse item, Guid? actor, bool myWork, bool mutationAllowed) =>
        mutationAllowed && myWork && item.Type == ApiType.TASK && actor.HasValue && item.AssigneeId == actor.Value;
    public static ApiStatus? Forward(ApiStatus status) => status switch {
        ApiStatus.TODO => ApiStatus.IN_PROGRESS,
        ApiStatus.IN_PROGRESS => ApiStatus.IN_REVIEW,
        ApiStatus.IN_REVIEW => ApiStatus.DONE, _ => null };
    public static ApiStatus? Backward(ApiStatus status) => status switch {
        ApiStatus.IN_PROGRESS => ApiStatus.TODO,
        ApiStatus.IN_REVIEW or ApiStatus.DONE => ApiStatus.IN_PROGRESS, _ => null };
}
