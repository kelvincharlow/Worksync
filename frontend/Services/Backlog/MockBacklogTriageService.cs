
using Worksync.Frontend.Features.Sprint.Models;

namespace Worksync.Frontend.Features.Sprint.Services;

public sealed class MockBacklogTriageService : IBacklogTriageService
{
    private readonly List<BacklogIdeaItem> _ideas = new();

    public MockBacklogTriageService()
    {
        SeedIdeas();
    }

    public Task<IReadOnlyList<BacklogIdeaItem>> GetIdeasAsync(
        string? searchQuery = null)
    {
        IEnumerable<BacklogIdeaItem> result = _ideas;

        if (!string.IsNullOrWhiteSpace(searchQuery))
        {
            var query = searchQuery.Trim();

            result = result.Where(idea =>
                idea.Title.Contains(query, StringComparison.OrdinalIgnoreCase) ||
                idea.MessageSnippet.Contains(query, StringComparison.OrdinalIgnoreCase) ||
                idea.AuthorName.Contains(query, StringComparison.OrdinalIgnoreCase) ||
                idea.MessageThread.Contains(query, StringComparison.OrdinalIgnoreCase));
        }

        var items = result
            .OrderByDescending(x => x.CreatedAt)
            .ToList();

        return Task.FromResult<IReadOnlyList<BacklogIdeaItem>>(items);
    }

    public Task MoveBucketAsync(
        Guid ideaId,
        TriageBucket targetBucket)
    {
        var index = _ideas.FindIndex(x => x.Id == ideaId);

        if (index < 0)
            throw new KeyNotFoundException("The selected idea was not found.");

        _ideas[index] = _ideas[index] with
        {
            Bucket = targetBucket
        };

        return Task.CompletedTask;
    }

    public Task<BacklogIdeaItem> AddIdeaAsync(
        string title,
        TriageBucket bucket,
        string authorName,
        string messageSnippet)
    {
        if (string.IsNullOrWhiteSpace(title))
            throw new ArgumentException("An idea title is required.", nameof(title));

        var idea = new BacklogIdeaItem(
            Guid.NewGuid(),
            title.Trim(),
            bucket,
            DateTimeOffset.UtcNow,
            authorName,
            CreateAvatarUrl(authorName),
            messageSnippet.Trim(),
            null)
        {
            MessageThread = messageSnippet.Trim()
        };

        _ideas.Insert(0, idea);

        return Task.FromResult(idea);
    }

    public Task PromoteToSprintBacklogAsync(Guid ideaId)
    {
        var index = _ideas.FindIndex(x => x.Id == ideaId);

        if (index < 0)
            throw new KeyNotFoundException("The selected idea was not found.");

        var idea = _ideas[index];

        if (idea.Bucket != TriageBucket.DefinitelyDo)
            throw new InvalidOperationException(
                "Only Definitely Do ideas can be promoted.");

        if (idea.PromotedTaskId.HasValue)
            return Task.CompletedTask;

        _ideas[index] = idea with
        {
            PromotedTaskId = Guid.NewGuid()
        };

        return Task.CompletedTask;
    }

    private void SeedIdeas()
    {
        var now = DateTimeOffset.UtcNow;

        _ideas.AddRange(new[]
        {
            new BacklogIdeaItem(
                Guid.NewGuid(),
                "Automate task assignment",
                TriageBucket.DefinitelyDo,
                now.AddDays(-2),
                "Sarah Mwangi",
                CreateAvatarUrl("Sarah Mwangi"),
                "Automatically assign tasks based on team availability.",
                null)
            {
                MessageThread =
                    "Our project managers currently assign tasks manually. " +
                    "We could automate assignments using team availability, " +
                    "workload and individual skills. This would reduce delays " +
                    "and improve workload distribution."
            },

            new BacklogIdeaItem(
                Guid.NewGuid(),
                "Add project activity logs",
                TriageBucket.DefinitelyDo,
                now.AddDays(-6),
                "James Otieno",
                CreateAvatarUrl("James Otieno"),
                "Track changes made to tasks and projects.",
                null)
            {
                MessageThread =
                    "It would help to have a history of changes made to a " +
                    "project. Team members should be able to see who changed " +
                    "a task, when it changed and what was updated."
            },

            new BacklogIdeaItem(
                Guid.NewGuid(),
                "Introduce project templates",
                TriageBucket.MaybeDo,
                now.AddDays(-3),
                "David Kimani",
                CreateAvatarUrl("David Kimani"),
                "Allow teams to create projects from reusable templates.",
                null)
            {
                MessageThread =
                    "Many projects follow similar workflows. Templates could " +
                    "help teams create projects faster with predefined tasks, " +
                    "milestones and responsibilities."
            },

            new BacklogIdeaItem(
                Guid.NewGuid(),
                "Add calendar integrations",
                TriageBucket.MaybeDo,
                now.AddDays(-9),
                "Mary Wanjiku",
                CreateAvatarUrl("Mary Wanjiku"),
                "Connect project deadlines to external calendars.",
                null)
            {
                MessageThread =
                    "It may be useful to synchronize task deadlines and " +
                    "project milestones with external calendars. We should " +
                    "evaluate the complexity and user demand first."
            },

            new BacklogIdeaItem(
                Guid.NewGuid(),
                "Create team performance reports",
                TriageBucket.MaybeDo,
                now.AddDays(-14),
                "Peter Maina",
                CreateAvatarUrl("Peter Maina"),
                "Provide visual reports on team delivery and progress.",
                null)
            {
                MessageThread =
                    "Managers could benefit from reports showing sprint " +
                    "completion, workload and delivery trends. We should " +
                    "consider which metrics are genuinely useful."
            },

            new BacklogIdeaItem(
                Guid.NewGuid(),
                "Build an internal messaging platform",
                TriageBucket.DontDo,
                now.AddDays(-20),
                "Alex Kamau",
                CreateAvatarUrl("Alex Kamau"),
                "Build a separate chat application inside WorkSync.",
                null)
            {
                MessageThread =
                    "The suggestion is to build a complete messaging " +
                    "platform. This overlaps with existing communication " +
                    "tools and would significantly increase maintenance."
            },

            new BacklogIdeaItem(
                Guid.NewGuid(),
                "Create a separate mobile-only product",
                TriageBucket.DontDo,
                now.AddDays(-30),
                "Grace Achieng",
                CreateAvatarUrl("Grace Achieng"),
                "Develop a completely separate mobile product.",
                null)
            {
                MessageThread =
                    "This suggestion proposes maintaining a separate " +
                    "mobile-only product. A responsive WorkSync experience " +
                    "is likely a more maintainable approach."
            }
        });
    }

    private static string CreateAvatarUrl(string name)
    {
        var encodedName = Uri.EscapeDataString(name);
        return $"https://ui-avatars.com/api/?name={encodedName}&background=E8EEFF&color=2563EB&size=80";
    }
}
