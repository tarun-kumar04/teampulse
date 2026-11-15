# ADR 0002: Provision AWS resources manually through the Management Console

- **Status:** Accepted for the current implementation
- **Date:** 2026-11-15
- **Decision owners:** TeamPulse project stakeholders

## Context

The TeamPulse assignment requires an AWS deployment using S3, a segmented VPC, an Application Load Balancer, ECS, ECR, RDS, DynamoDB, EventBridge, Lambda, Secrets Manager, least-privilege IAM, network controls, TLS, and CloudWatch. The current implementation is a case study and the requested deployment workflow is manual.

## Decision

Provision and configure the required AWS resources manually through the AWS Management Console, following the ordered procedure and resource/security checklist in [the AWS manual deployment plan](../architecture/aws-manual-deployment.md).

Do not create Terraform files, modules, state, plans, CloudFormation templates, CDK apps, or other infrastructure-as-code configurations as part of the current implementation. Terraform may be evaluated only as an optional future enhancement after a separate approval and decision.

## Rationale

- This follows the requested manual AWS Management Console workflow while keeping all AWS services and security requirements in the assignment's architecture.
- A written dependency order and configuration checklist makes the manual process reviewable and repeatable without introducing infrastructure code.
- Deferring Terraform avoids mixing an optional future capability into the current delivery scope.

## Consequences

- Console steps must record the selected account, region, resource names, network ranges, identifiers, configuration choices, and verification evidence without recording secrets.
- Manual changes are more susceptible to drift and human error than reviewed infrastructure code; use the documented checklist, least privilege, peer review, and post-deployment verification.
- Never store passwords, access keys, session tokens, private keys, or secret values in this repository or deployment notes. Store runtime secrets in Secrets Manager.
- Infrastructure changes and teardown require a human operator with approved account access. Do not perform AWS changes without explicit authorization.
- Terraform is not a current tool requirement and does not appear in the current implementation roadmap.

## Revisit when

Revisit only if the project explicitly approves an infrastructure-as-code enhancement, or if repeatability, audit, drift, or environment-count requirements make manual provisioning insufficient. Any future Terraform adoption requires a separate ADR, state/security design, and migration plan.
