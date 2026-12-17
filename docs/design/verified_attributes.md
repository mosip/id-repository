## What are Verified Attributes?

Verified attributes refer to the user attributes which are verified by a trusted entity.

In MOSIP ID-Repo, both add-identity and update-identity endpoints takes the list of verified attributes as input. The same feature is enhanced by provisioning the input of verification metadata for each verified user attribute. We have introduced v2 version of add-identity and update-identity to take verification metadata for verified user attributes.

A user attribute can be verified by multiple trust frameworks. ID Repository uses the trust framework and verification process to match verification metadata during updates.


## Change of datatype in the v2 endpoints
Currently, verified attributes holds list of strings. Each element in the list is the field Id defined in the identity schema.

In v2 version of the create and update identity endpoint, verified attributes datatype is changed to List<VerificationMetadata>. Each element in the list is the verification metadata from a specific
"trustFramework" and "verificationProcess". The optional `metadata` object carries the details of the verification.

## Principles

1. The v2 API accepts an optional `verifiedAttributes` list. Each entry requires a non-blank `trustFramework`, a non-blank `verificationProcess`, and a non-empty `claims` list.
2. ID Repository stores verification metadata in the identity JSON and drops claims whose fields have no value in either the request or the stored identity.
3. On update, an incoming entry replaces stored metadata with the same trust framework and verification process, matched case-insensitively. For other stored entries, claims for fields supplied in the update are removed. Entries with no remaining claims are dropped.
4. During a v2 metadata merge, legacy verified claim names are read as a metadata entry with `NA` for both framework and process.
5. Credentials share verified attributes with IDA when the data-share policy allows them.

## Example v2 create request

Send the request to `POST /idrepository/v1/identity/v2`. The identity block shows the verified claim. Include the other fields required by your deployed identity schema.

   ```json
   {
    "id": "mosip.id.create",
    "version": "v2",
    "requesttime": "2025-07-01T17:01:23.202Z",
    "request": {
        "identity": {
            "IDSchemaVersion": 0.1,
            "fullName": [
                {
                    "language": "eng",
                    "value": "qwerty"
                }
            ]
        },
        "registrationId": "278474680010922202404180640",
        "verifiedAttributes": [
            {
                "trustFramework": "eidas",
                "verificationProcess": "online_video",
                "claims": [
                    "fullName"
                ],
                "metadata": {
                    "trust_framework": "eidas",
                    "time": "2025-06-29T06:03:22.339Z",
                    "assurance_level": "Gold",
                    "verification_process": "online_video"
                }
            }
        ]
    }
   }
   ```
