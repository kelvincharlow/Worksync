namespace Worksync.Frontend.Models.Projects.Api;

public class EligibleUserPageResponse
{
    public List<EligibleUserResponse> Content { get; set; } = new();

    public int Page { get; set; }

    public int Size { get; set; }

    public long TotalElements { get; set; }
}