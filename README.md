# Cloud APIM - Otoroshi Biscuit Studio

[![Tests Status](https://github.com/cloud-apim/otoroshi-biscuit-studio/actions/workflows/test-extension.yml/badge.svg)](https://github.com/cloud-apim/otoroshi-biscuit-studio/actions/workflows/test-extension.yml)

![](/images/otoroshi-biscuit-studio-logo.png)

The Otoroshi Biscuit Studio is set of [Otoroshi](https://github.com/MAIF/otoroshi) plugins to use Biscuit Tokens into your Gateway.

## Reference Documentation

The Otoroshi Biscuit Studio documentation is available here : https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/overview

## Installation 

Follow this guide in order to get Otoroshi with the Biscuit Studio Extension.
### Download Otoroshi

[ ![Download Otoroshi](https://img.shields.io/github/release/MAIF/otoroshi.svg) ](https://github.com/MAIF/otoroshi/releases/download/v18.2.0/otoroshi.jar)

```sh
curl -L -o otoroshi.jar 'https://github.com/MAIF/otoroshi/releases/download/v18.2.0/otoroshi.jar'
```

### Download the Biscuit Studio extension
  
[![Download Otoroshi Biscuit Studio extension](https://img.shields.io/github/release/cloud-apim/otoroshi-biscuit-studio.svg) ](https://github.com/cloud-apim/otoroshi-biscuit-studio/releases/download/2.2.0/otoroshi-biscuit-studio-2.2.0.jar)

You can download the latest release of `otoroshi-biscuit-studio` from https://github.com/cloud-apim/otoroshi-biscuit-studio/releases/latest

```sh
curl -L -o biscuit-studio-extension.jar 'https://github.com/cloud-apim/otoroshi-biscuit-studio/releases/download/2.2.0/otoroshi-biscuit-studio-2.2.0.jar'
```

### Run Otoroshi with the Biscuit Studio Extension

```sh
java -cp "./biscuit-studio-extension.jar:./otoroshi.jar" -Dotoroshi.adminLogin=admin -Dotoroshi.adminPassword=password -Dotoroshi.storage=file play.core.server.ProdServerStart
```

Open http://otoroshi.oto.tools:8080/ in your browser

Default Otoroshi UI credentials : admin / password
## Entities
  - [KeyPairs](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/entities/keypairs)
  - [Verifiers](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/entities/verifiers)
  - [Attenuators](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/entities/attenuators)
  - [RBAC Policies](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/entities/rbac)
  - [Remote Facts Loader](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/entities/remotefacts)
  - [Forges](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/entities/forges)
## Plugins
 - [Verifier plugin](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/plugins/verifiers)
 - [Attenuator plugin](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/plugins/attenuators)
 - [Client Credentials plugin](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/plugins/clientcredentials)
 - [Biscuit to User plugin](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/plugins/biscuit-user-extractor)
 - [User to Biscuit plugin](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/plugins/user-to-biscuit)
 - [Biscuit to ApiKey Bridge Plugin](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/plugins/apikeybridge)
 - [Public Keys exposition](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/plugins/keypairsexposition)

### Biscuit Studio API Reference

[API Reference](https://cloud-apim.github.io/otoroshi-biscuit-studio/docs/api)

## Development

The tools (JDK 17, sbt, node) and the tasks of the project are declared in [`mise.toml`](./mise.toml), for [mise](https://mise.jdx.dev):

```sh
mise install              # the tools
mise tasks                # every task
mise run test             # every test suite
mise run assembly         # the fat jar, in target/scala-3.x.y/otoroshi-biscuit-studio-assembly_3-dev.jar
mise run doc:dev          # the documentation website with hot reload
```

The documentation website is not committed: its source is in [`documentation/`](./documentation), and pushing to `main`
with changes under `documentation/` triggers [`.github/workflows/documentation.yaml`](./.github/workflows/documentation.yaml),
which builds it and publishes it to GitHub Pages as an artifact.

## Funding

This project was funded by the French Government under the [France 2030 plan](https://www.economie.gouv.fr/france-2030), operated by [Cap Digital](https://www.capdigital.com/) and [Bpifrance](https://www.bpifrance.fr/), and is supported by the European Union – [NextGenerationEU](https://next-generation-eu.europa.eu/).

<img src="https://www.info.gouv.fr/upload/media/organization/0001/01/sites_default_files_contenu_illustration_2022_03_logotype-blanc.jpg" width="100" height="100" />

<img src="https://presse.bpifrance.fr/wp-content/uploads/2025/06/13dd09b1598e84ec026a9181fe6988a3-l.jpg" width="200" height="100" />

<img src="https://cloud-apim.github.io/otoroshi-biscuit-studio/img/etiquette.png" width="200" height="100" />
