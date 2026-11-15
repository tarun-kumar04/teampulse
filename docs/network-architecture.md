# TeamPulse Network Architecture

## Evidence and scope

This diagram uses the deployment facts explicitly provided with this documentation request: AWS Region `ap-south-1`; API Gateway forwarding to an ALB over HTTP; ALB listener port 80; six ECS Fargate services in application subnets with public IP assignment enabled; RDS PostgreSQL in private data subnets; and the web frontend hosted by AWS Amplify. The unused S3 ZIP bucket is not shown as the frontend origin.

Those deployment assertions could not be independently checked from repository files or AWS account state. The repository has no exported VPC inventory, subnet CIDRs/IDs, route tables, API Gateway integrations/routes, ALB target groups, security-group rules, IAM policies, or deployment manifest. Unknown values are labelled; do not treat dotted/unverified components as confirmed deployed resources.

## Network diagram

```mermaid
flowchart LR
    User["Employees / managers"] -->|"HTTPS to Amplify host"| Amplify["AWS Amplify frontend hosting<br/>User-provided deployment fact"]
    User -->|"Browser API calls over HTTPS"| APIGW["Amazon API Gateway<br/>Route patterns unverified"]
    APIGW -->|"HTTP :80<br/>Provided integration protocol/port"| ALB["Application Load Balancer<br/>HTTP listener :80"]

    subgraph Region["AWS Region: ap-south-1 (provided)"]
        subgraph VPC["VPC — CIDR not supplied / not repository-verified"]
            IGW["Internet Gateway<br/>Presence and route associations not verified"]
            PublicRT["Route tables<br/>IDs and associations unknown"]

            subgraph Public["Public subnets<br/>CIDRs / AZs / route table unknown"]
                ALB
            end

            subgraph App["Application subnets<br/>CIDRs / AZs / route table unknown<br/>ECS public-IP assignment enabled"]
                ECS["ECS Fargate cluster / services"]
                I["Identity Service"]
                H["Habit Service"]
                C["Challenge Service"]
                E["Event Tracking Service"]
                N["Insight Service"]
                NO["Notification Service"]

                ECS --> I
                ECS --> H
                ECS --> C
                ECS --> E
                ECS --> N
                ECS --> NO
            end

            subgraph Data["Private data subnets<br/>CIDRs / AZs / route table unknown"]
                RDS[("Amazon RDS for PostgreSQL<br/>Private placement stated")]
            end

            ALB -->|"HTTP target port / listener rules unknown"| ECS
            I -->|"PostgreSQL; cloud port/security rule not supplied"| RDS
            H -->|"PostgreSQL; cloud port/security rule not supplied"| RDS
            C -->|"PostgreSQL; cloud port/security rule not supplied"| RDS
            E -->|"PostgreSQL; cloud port/security rule not supplied"| RDS
            NO -->|"PostgreSQL; cloud port/security rule not supplied"| RDS
            H -->|"Synchronous REST for shared-habit authorization"| I
        end
    end

    IGW -.-> PublicRT
    PublicRT -.-> Public
    PublicRT -.-> App
    App -.-> Data

    Dynamo[("DynamoDB<br/>AWS account presence not verified")] -.-> N
    Bus["EventBridge<br/>Publisher code exists; AWS rules/targets unverified"] -.-> ECS
    ECR["Amazon ECR<br/>Image registry not verified in repository"] -.-> ECS
    Secrets["AWS Secrets Manager<br/>Deployment use not verified"] -.-> ECS
    IAM["IAM execution/task roles<br/>Actual policies not supplied"] -.-> ECS
    SG["Security Groups<br/>Rule sets not supplied"] -.-> VPC
    CW["CloudWatch<br/>Deployment/configuration not supplied"] -.-> ECS
```

### Traffic and port summary

| Flow                                                        | Protocol / port                                | Confidence and limitation                                                                                                                 |
| ----------------------------------------------------------- | ---------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- |
| User browser → Amplify                                      | HTTPS                                          | Hosting provider is provided; deployed host/domain and Amplify origin settings are not in the repository.                                 |
| Browser → API Gateway                                       | HTTPS                                          | The Gateway is described as deployed, but its URL, route resources, authorizers, and frontend route mapping were not supplied.            |
| API Gateway → ALB                                           | HTTP, port 80                                  | Explicitly provided for the current integration. No HTTPS listener is asserted on the ALB.                                                |
| ALB → ECS tasks                                             | HTTP; target port unknown                      | ALB listener-rule paths and target-group ports are not available. Do not infer the Dockerfile's EXPOSE value is the deployed target port. |
| ECS tasks → RDS                                             | PostgreSQL; deployed port/rules unknown        | RDS is stated to be in private data subnets. No inbound security-group rule or per-service DB topology was supplied.                      |
| ECS tasks → DynamoDB/EventBridge/AWS control-plane services | AWS service APIs; endpoint and routing unknown | SDK/publisher code exists; live AWS resources and VPC endpoints/NAT are not verified.                                                     |

## Network/security layers

- **VPC and routing:** Region is `ap-south-1`. The VPC CIDR, subnet CIDRs/AZs, Internet Gateway attachment, route-table destinations, and subnet associations are absent from repository evidence. The labels above intentionally do not invent values.
- **Ingress:** API Gateway calls the ALB listener on cleartext HTTP port 80, as specified for the current integration. Public API Gateway route patterns and ALB target rules are not known. Amplify is the stated frontend host; neither CloudFront nor the S3 ZIP storage bucket is represented as the live frontend origin.
- **Compute:** Six current service workloads are identified: Identity, Habit, Challenge, Event Tracking, Insight, and Notification. ECS tasks use application subnets with public IP assignment enabled, so this is not a fully private task design. Actual subnet routing and task security-group restrictions must be verified before drawing stronger exposure claims.
- **Data:** RDS PostgreSQL is stated to be placed in private data subnets. DynamoDB is used by the Insight implementation, but an AWS table/resource and its network/IAM configuration were not evidenced in the repository. Local DynamoDB is a separate Compose service.
- **Events:** EventBridge publisher code and local routing exist. The repository documents no deployed AWS EventBridge rules/targets or Lambda runtime. No Lambda is shown as deployed. The event-driven production chain remains unverified/incomplete.
- **Identity and controls:** IAM roles, Secrets Manager, Security Groups, and CloudWatch are deployment concerns, but no actual role policies, secret references, group rules, dashboards, or alarms were provided. Dotted links in the diagram are status notes, not confirmed network permissions.

## Security boundaries and trade-offs

The intended boundaries are API Gateway/ALB ingress, service-owned ECS workloads, a private RDS data layer, and IAM-scoped access to AWS-managed services. Public IP assignment on ECS application subnets is a current trade-off: it differs from a private-subnet-only workload and increases the importance of verifying route tables, task security-group ingress/egress, ALB target reachability, and task IAM. RDS placement in private subnets limits direct public exposure, but actual security-group rules were not available for review. The API Gateway-to-ALB HTTP hop is unencrypted within the current stated design; do not describe the ALB listener as HTTPS. The deployed routes, authorization policies, and client-to-Gateway setup need an AWS-console review before this drawing can be treated as an audited as-built diagram.

## AWS components: status register

| Component                                              | Status in this document                                                                                  |
| ------------------------------------------------------ | -------------------------------------------------------------------------------------------------------- |
| VPC, public/application/data subnet roles              | Region and subnet roles are provided; CIDR, route tables, AZs, and associations unknown.                 |
| Internet Gateway                                       | Required in the requested network view; actual attachment/route configuration not evidenced.             |
| API Gateway → ALB HTTP :80                             | Provided current integration; route details unknown.                                                     |
| ALB                                                    | Listener on HTTP :80 provided; target groups and network scheme not evidenced.                           |
| ECS Fargate and six services                           | Provided current deployment fact; application-subnet public-IP assignment enabled.                       |
| RDS PostgreSQL                                         | Provided private data-subnet placement; exact endpoint, port, DB separation, and security rules unknown. |
| DynamoDB                                               | Insight service code and local setup use DynamoDB; deployed AWS resource is unverified.                  |
| EventBridge                                            | Conditional publishers and local simulation code exist; production bus/rules/targets unverified.         |
| Lambda                                                 | No deployed Lambda is confirmed by repository configuration; omitted as a live component.                |
| ECR, Secrets Manager, IAM, Security Groups, CloudWatch | Not confirmed by repository deployment artifacts; verify in AWS before treating them as live.            |
| AWS Amplify                                            | Frontend host provided. Exact app/domain/build settings unknown.                                         |
| CloudFront                                             | Not confirmed and omitted.                                                                               |
| Recommendation Microservice                            | Not present in repository and not included in the deployed workload list.                                |
