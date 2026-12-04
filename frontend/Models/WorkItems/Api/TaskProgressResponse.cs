namespace Worksync.Frontend.Models.WorkItems.Api;

public sealed record TaskProgressResponse(long TotalTasks, long DoneTasks)
{
    public bool IsValid => TotalTasks >= 0 && DoneTasks >= 0 && DoneTasks <= TotalTasks;
    public int Percentage => TotalTasks == 0 ? 0 : (int)Math.Round(100d * DoneTasks / TotalTasks);
}
