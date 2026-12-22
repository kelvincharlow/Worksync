
using Worksync.Frontend.Features.Sprint.Models;

namespace Worksync.Frontend.Features.Sprint.Services;

public interface IBacklogTriageService
{
    Task<IReadOnlyList<BacklogIdeaItem>> GetIdeasAsync(
        string? searchQuery = null);

    Task MoveBucketAsync(
        Guid ideaId,
        TriageBucket targetBucket);

    Task<BacklogIdeaItem> AddIdeaAsync(
        string title,
        TriageBucket bucket,
        string authorName,
        string messageSnippet);

    Task PromoteToSprintBacklogAsync(Guid ideaId);
}
