using System;
using System.Collections.Generic;
using System.Linq;

namespace Worksync.Frontend.Components.Notifications;

public class Notice
{
    public string Actor { get; set; } = "";
    public string Kind { get; set; } = "";
    public string Target { get; set; } = "";
    public string Project { get; set; } = "";
    public string Detail { get; set; } = "";
    public string Time { get; set; } = "";
    public bool Read { get; set; }
    public string? Decision { get; set; }
    public bool Archived { get; set; }
    public bool Selected { get; set; }

    public string Initials => string.Concat(
        Actor.Split(' ', StringSplitOptions.RemoveEmptyEntries)
            .Take(2).Select(s => char.ToUpperInvariant(s[0])));
}

public class NotificationStore
{
    public event Action? Changed;
    public void Refresh() => Changed?.Invoke();

    public List<Notice> Items { get; } = new()
    {
        new() { Actor="Yahya Musa", Kind="Comment",
            Target="Fix this front end", Project="Workel",
            Detail="Hi team, I really love what you did! Let's chat about it on a call.",
            Time="15 min ago" },
        new() { Actor="Yahya Musa", Kind="Request",
            Target="Workel", Project="Project name", Time="20 min ago" },
        new() { Actor="Amina Noor", Kind="Urgent",
            Target="Prepare moodboard for website", Project="Branding",
            Detail="Due today", Time="35 min ago" },
        new() { Actor="Yassine Ali", Kind="Folder",
            Target="Created a folder", Project="UI/UX Design",
            Detail="/Projects/Design assets", Time="1 hour ago" },
        new() { Actor="Yahya Musa", Kind="Event",
            Target="Created an event", Project="Workel",
            Detail="Meeting with Alexander Jane · Today, 10:00 AM",
            Time="2 hours ago" },
        new() { Actor="Jane Alexander", Kind="Mention",
            Target="Design review", Project="Workel",
            Detail="Please review the latest design when you get a moment.",
            Time="3 hours ago" },
        new() { Actor="Maya Kim", Kind="Request",
            Target="Website refresh", Project="Website", Time="Yesterday" }
    };

    public IEnumerable<Notice> Filter(string tab) =>
        Items.Where(n => !n.Archived &&
            (tab == "All" || n.Kind == (tab == "Mentions" ? "Mention" : tab)));

    public int Count(string tab) => Filter(tab).Count(n => !n.Read);

    public void ReadAll()
    {
        foreach (var n in Items) n.Read = true;
        Refresh();
    }
}