/* Copyright 2009 Palm, Inc.  All rights reserved. */
/*global PickerAssistant: false, LocalThumbsModel: true, LocalFullModel: false, Mojo: false, Photos: false, $L: false, MojoLoader: false */

function LocalThumbsModel(album, picAssistant) {
	var photosLib = MojoLoader.require({
		name: "photos",
		version: "1.0"
	}).photos;

	var model = photosLib.MakeThumbsMetasceneModel(album);
	model.onSelect = function(item) {
		var callParams = {
			albumName: album.name,
			albumCount: album.total.images,
			albumFilter: "",
			albumID: album._id,
			imageIndex: 0,
			pickerAssistant: picAssistant,
			path: item.path
		};
		var sceneName = PickerAssistant.getScene(
			picAssistant.params.crop ?
				'imagefullcrop' : 'imagefull');
		picAssistant.getStageController().pushScene(
			sceneName, callParams);
	};
	return model;
}

