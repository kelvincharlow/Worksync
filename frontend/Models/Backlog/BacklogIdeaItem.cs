
namespace Worksync.Frontend.Features.Sprint.Models;

public sealed record BacklogIdeaItem(
    Guid Id,
    string Title,
    TriageBucket Bucket,
    DateTimeOffset CreatedAt,
    string AuthorName,
    string AuthorAvatarUrl,
    string MessageSnippet,
    Guid? PromotedTaskId)
{
    public string MessageThread { get; init; } = string.Empty;
}
